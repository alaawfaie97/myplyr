"""Subscription-scoped EPG, catch-up validation and reminders for MyPlyr.

No provider requests run on import or reminder polling. The host registers the
raw live catalog using register_channels(items, globals()) after loading it.
All provider I/O stays in the host's bounded xtream_call implementation.
"""
from __future__ import annotations

import base64
import binascii
from contextlib import nullcontext
from datetime import datetime, timedelta, timezone
import hashlib
import html
import json
import math
import re
import threading
import time
from urllib.parse import quote, urlsplit

_LOCK = threading.RLock()
_CHANNELS = {}
_CACHE = {}
_MAX_SCOPES = 8
_MAX_CHANNELS = 100000
_MAX_PROGRAMS = 3000
_MAX_REMINDERS = 200
_TIMEOUT = 8


class EpgError(ValueError):
    pass


def clear_cache():
    """Invalidate metadata after subscription changes or backup restore."""
    with _LOCK:
        _CHANNELS.clear()
        _CACHE.clear()


def _now(ctx):
    clock = ctx.get('_epg_now')
    return float(clock() if callable(clock) else time.time())


def _subscription(ctx):
    sub = dict(ctx['active_sub']() or {})
    user, password = (sub.get('user'), sub.get('pass'))
    if not user or not password:
        user, password = ctx['get_creds']()
    hosts = sub.get('hosts')
    hosts = sorted(str(host) for host in hosts) if isinstance(hosts, list) and hosts else [str(sub.get('host', ''))]
    identity = [sub.get('name', ''), hosts, str(user or ''), str(password or '')]
    scope = hashlib.sha256(json.dumps(identity, ensure_ascii=False,
                          sort_keys=True).encode('utf-8')).hexdigest()[:32]
    return scope, sub, str(user or ''), str(password or '')


def _stream_id(value):
    value = str(value if value is not None else '')
    if not re.fullmatch(r'[0-9]{1,12}', value) or int(value) < 1:
        raise EpgError('معرّف القناة غير صالح')
    return value


def _flag(value):
    return str(value).strip().lower() in ('1', 'true', 'yes')


def _integer(value, default=0):
    try:
        return int(value)
    except (ValueError, TypeError, OverflowError):
        return default


def _text(value, limit=500, decode=False):
    text = str(value or '')[:limit * 4]
    if decode and text and re.fullmatch(r'[A-Za-z0-9+/]+={0,2}', text):
        try:
            decoded = base64.b64decode(text + '=' * (-len(text) % 4),
                                       validate=True).decode('utf-8')
            if decoded and all(c.isprintable() or ord(c) in (10, 13, 9) for c in decoded):
                text = decoded
        except (ValueError, UnicodeError, binascii.Error):
            pass
    text = html.unescape(re.sub(r'<[^>]*>', '', text))
    return ''.join(c for c in text if c.isprintable() or ord(c) in (10, 9))[:limit].strip()


def register_channels(items, ctx):
    """Register authoritative archive flags from a successful raw live list."""
    if not isinstance(items, list):
        return
    scope, _, _, _ = _subscription(ctx)
    channels = {}
    for item in items[:_MAX_CHANNELS]:
        if not isinstance(item, dict):
            continue
        try:
            sid = _stream_id(item.get('stream_id', item.get('id')))
        except EpgError:
            continue
        channels[sid] = {
            'id': sid, 'name': _text(item.get('name'), 300),
            'archive': _flag(item.get('tv_archive')),
            'archive_days': max(0, min(365, _integer(item.get('tv_archive_duration')))),
            'epg_channel_id': _text(item.get('epg_channel_id'), 200),
        }
    with _LOCK:
        _CHANNELS[scope] = (_now(ctx), channels)
        while len(_CHANNELS) > _MAX_SCOPES:
            old = next(iter(_CHANNELS))
            _CHANNELS.pop(old, None)
            for key in [k for k in _CACHE if k[0] == old]:
                _CACHE.pop(key, None)


def _channel(scope, sid, ctx):
    with _LOCK:
        registered = _CHANNELS.get(scope)
        channel = registered[1].get(sid) if registered else None
    if not channel or _now(ctx) - registered[0] > 86400:
        raise EpgError('حدّث قائمة البث المباشر ثم اختر القناة مجدداً')
    return channel


def _epoch(value):
    try:
        number = float(value)
        if number > 100000000000:
            number /= 1000.0
        if math.isfinite(number) and 946684800 <= number <= 7258118400:
            return int(number)
    except (ValueError, TypeError, OverflowError):
        pass
    return None


def _datetime(value):
    if not isinstance(value, str) or len(value) > 64:
        return None
    try:
        return datetime.fromisoformat(value.strip().replace('Z', '+00:00'))
    except ValueError:
        return None


def _timestamp(row, epoch_keys, date_keys, inferred_tz=None):
    for key in epoch_keys:
        number = _epoch(row.get(key))
        if number is not None:
            return number
    for key in date_keys:
        date = _datetime(row.get(key))
        if date is not None:
            if date.tzinfo is None:
                if inferred_tz is None:
                    continue  # Never silently interpret provider wall time as PC time.
                date = date.replace(tzinfo=inferred_tz)
            return _epoch(date.timestamp())
    return None


def _infer_timezone(rows):
    for row in rows:
        if not isinstance(row, dict):
            continue
        stamp = _timestamp(row, ('start_timestamp', 'start_ts'), ())
        end = _timestamp(row, ('stop_timestamp', 'end_timestamp', 'stop_ts'), ())
        date = _datetime(row.get('start'))
        if stamp is not None and end is not None and 0 < end - stamp <= 86400 and date is not None:
            if date.tzinfo is not None:
                if abs(date.timestamp() - stamp) < 60:
                    return date.tzinfo
                continue
            offset = int(date.replace(tzinfo=timezone.utc).timestamp() - stamp)
            if abs(offset) <= 14 * 3600 and offset % 60 == 0:
                return timezone(timedelta(seconds=offset))
    return None


def _archive_start(row, stamp):
    """Use validated provider wall time for Xtream's local-time path format."""
    date = _datetime(row.get('start'))
    if date is not None:
        if date.tzinfo is not None:
            if abs(date.timestamp() - stamp) < 60:
                return date.strftime('%Y-%m-%d:%H-%M')
        else:
            offset = date.replace(tzinfo=timezone.utc).timestamp() - stamp
            if abs(offset) <= 14 * 3600 and offset % 60 == 0:
                return date.strftime('%Y-%m-%d:%H-%M')
    return datetime.fromtimestamp(stamp, timezone.utc).strftime('%Y-%m-%d:%H-%M')


def _normalize(rows, sid):
    if not isinstance(rows, list):
        raise EpgError('رد دليل البرامج غير صالح')
    rows = rows[:_MAX_PROGRAMS]
    inferred_tz = _infer_timezone(rows)
    programs, seen, skipped = [], set(), 0
    for row in rows:
        if not isinstance(row, dict):
            skipped += 1
            continue
        start = _timestamp(row, ('start_timestamp', 'start_ts'), ('start',), inferred_tz)
        end = _timestamp(row, ('stop_timestamp', 'end_timestamp', 'stop_ts'),
                         ('end', 'stop'), inferred_tz)
        if start is None or end is None or not 0 < end - start <= 86400:
            skipped += 1
            continue
        title = _text(row.get('title') or row.get('name'), 500, decode=True) or 'برنامج'
        identity = (start, end, title)
        if identity in seen:
            continue
        seen.add(identity)
        pid = hashlib.sha256((sid + '|' + str(start) + '|' + str(end) + '|' + title)
                             .encode('utf-8')).hexdigest()[:24]
        programs.append({
            'id': pid, 'stream_id': sid, 'title': title,
            'description': _text(row.get('description'), 8000, decode=True),
            'start': start, 'end': end,
            '_has_archive': None if 'has_archive' not in row else _flag(row['has_archive']),
            '_archive_start': _archive_start(row, start),
        })
    programs.sort(key=lambda program: (program['start'], program['end']))
    return programs, skipped


def _archive_available(program, channel, now):
    minute_start = program['start'] - program['start'] % 60
    return bool(channel['archive'] and channel['archive_days'] > 0
                and program.get('_has_archive') is not False
                and minute_start >= now - channel['archive_days'] * 86400
                and program['end'] <= now
                and (program['end'] - minute_start) // 60 >= 1)


def _public(program, channel, now):
    result = {key: value for key, value in program.items() if not key.startswith('_')}
    result['archive_available'] = _archive_available(program, channel, now)
    return result


def _programs(scope, sid, mode, ctx):
    now, key = _now(ctx), (scope, sid, mode)
    with _LOCK:
        cached = _CACHE.get(key)
    if cached and now - cached[0] < (60 if mode == 'now' else 120):
        return cached[1], cached[2]
    action = 'get_short_epg' if mode == 'now' else 'get_simple_data_table'
    extra = {'stream_id': sid}
    if mode == 'now':
        extra['limit'] = 8
    try:
        response = ctx['xtream_call'](action, extra, timeout=_TIMEOUT)
    except Exception:
        raise EpgError('تعذّر تحميل دليل البرامج. تحقّق من اتصال الاشتراك وأعد المحاولة') from None
    if _subscription(ctx)[0] != scope:
        raise EpgError('تغيّر الاشتراك أثناء التحميل. اختر القناة مجدداً')
    if not isinstance(response, dict) or response.get('error'):
        raise EpgError('المزوّد لم يُرجع دليل برامج صالحاً لهذه القناة')
    programs, skipped = _normalize(response.get('epg_listings', []), sid)
    with _LOCK:
        _CACHE[key] = (now, programs, skipped)
        while len(_CACHE) > 256:
            _CACHE.pop(next(iter(_CACHE)), None)
    return programs, skipped


def _find_program(scope, sid, pid, ctx):
    if not isinstance(pid, str) or not re.fullmatch(r'[a-f0-9]{24}', pid):
        raise EpgError('معرّف البرنامج غير صالح')
    with _LOCK:
        for mode in ('schedule', 'now'):
            cached = _CACHE.get((scope, sid, mode))
            if cached and _now(ctx) - cached[0] < 1800:
                for program in cached[1]:
                    if program['id'] == pid:
                        return dict(program)
    raise EpgError('حدّث جدول القناة ثم أعد المحاولة')


def _archive_url(sub, user, password, sid, program):
    host = str(sub.get('host') or '').strip()
    parts = urlsplit(host if '://' in host else 'http://' + host)
    if (parts.scheme not in ('http', 'https') or not parts.hostname or parts.username
            or parts.password or parts.path not in ('', '/') or parts.query or parts.fragment):
        raise EpgError('عنوان سيرفر الاشتراك غير صالح للأرشيف')
    minute_start = program['start'] - program['start'] % 60
    duration = (program['end'] - minute_start) // 60
    return ('%s://%s/timeshift/%s/%s/%d/%s/%s.ts' %
            (parts.scheme, parts.netloc, quote(user, safe=''), quote(password, safe=''),
             duration, program['_archive_start'], sid))


def _reminder_record(item):
    if not isinstance(item, dict) or not isinstance(item.get('id'), str):
        return None
    if not re.fullmatch(r'[a-f0-9]{24}', item['id']):
        return None
    start, end = _epoch(item.get('start')), _epoch(item.get('end'))
    if start is None or end is None or not 0 < end - start <= 86400:
        return None
    try:
        sid = _stream_id(item.get('stream_id'))
    except EpgError:
        return None
    result = {'id': item['id'], 'stream_id': sid,
              'title': _text(item.get('title'), 500),
              'channel': _text(item.get('channel'), 300), 'start': start, 'end': end}
    notified = _epoch(item.get('notified_at'))
    if notified is not None:
        result['notified_at'] = notified
    return result


def _reminders(body, scope, ctx):
    action = body.get('action', 'list')
    if action not in ('list', 'poll', 'add', 'remove'):
        raise EpgError('إجراء التذكير غير صالح')
    now = int(_now(ctx))
    with ctx.get('_state_lock', nullcontext()):
        state = ctx['load_state']()
        buckets = state.get('epg_reminders')
        buckets = dict(buckets) if isinstance(buckets, dict) else {}
        values = buckets.get(scope)
        values = values if isinstance(values, list) else []
        # Ignore malformed imported/legacy entries; expire old notifications.
        values = [record for record in (_reminder_record(item) for item in values[:_MAX_REMINDERS])
                  if record is not None and record['end'] > now - 86400]
        changed, due = False, []
        if action == 'add':
            sid = _stream_id(body.get('stream_id'))
            channel = _channel(scope, sid, ctx)
            program = _find_program(scope, sid, body.get('program_id'), ctx)
            if program['start'] <= now:
                raise EpgError('التذكير متاح للبرامج التي لم تبدأ بعد')
            if not any(item['id'] == program['id'] for item in values):
                if len(values) >= _MAX_REMINDERS:
                    raise EpgError('وصلت إلى حد التذكيرات. احذف تذكيراً قديماً')
                values.append({'id': program['id'], 'stream_id': sid,
                               'title': program['title'], 'channel': channel['name'],
                               'start': program['start'], 'end': program['end']})
                changed = True
        elif action == 'remove':
            pid = body.get('program_id')
            remaining = [item for item in values if item['id'] != pid]
            changed = len(remaining) != len(values)
            values = remaining
        elif action == 'poll':
            for item in values:
                if item['start'] <= now and not item.get('notified_at'):
                    item['notified_at'] = now
                    changed = True
                    if now < item['end'] and now - item['start'] <= 120:
                        due.append(dict(item))
        if changed:
            buckets[scope] = values
            state['epg_reminders'] = buckets
            ctx['save_state'](state)
    values.sort(key=lambda item: item['start'])
    return {'ok': True, 'scope': scope, 'reminders': values, 'due': due,
            'running_only': True, 'server_time': now}


def handle_api(path, body, ctx):
    """Return JSON for owned API routes, and None for unrelated routes."""
    routes = ('/api/epg_now', '/api/epg_schedule', '/api/epg_archive', '/api/epg_reminders')
    if path not in routes:
        return None
    try:
        if not isinstance(body, dict):
            raise EpgError('الطلب غير صالح')
        scope, sub, user, password = _subscription(ctx)
        if path == '/api/epg_reminders':
            return _reminders(body, scope, ctx)
        sid = _stream_id(body.get('stream_id'))
        channel = _channel(scope, sid, ctx)
        now = _now(ctx)
        if path == '/api/epg_archive':
            program = _find_program(scope, sid, body.get('program_id'), ctx)
            if not _archive_available(program, channel, now):
                raise EpgError('هذا البرنامج خارج فترة الأرشيف المتاحة من المزوّد')
            source = _archive_url(sub, user, password, sid, program)
            prepare = ctx.get('epg_start_archive')
            if not callable(prepare):
                raise EpgError('تشغيل الأرشيف غير متاح في هذا الإصدار')
            try:
                playback = prepare(source)
            except Exception:
                raise EpgError('تعذّر تجهيز الأرشيف. تحقّق من المزوّد وتوفّر ffmpeg') from None
            if _subscription(ctx)[0] != scope:
                raise EpgError('تغيّر الاشتراك أثناء تجهيز الأرشيف')
            url = playback.get('url', '') if isinstance(playback, dict) else ''
            # Never expose source credentials in an API response, link, or player log.
            if not isinstance(url, str) or not re.fullmatch(r'/epg-media/[A-Za-z0-9_-]{16,128}', url):
                raise EpgError('تعذّر تجهيز الأرشيف. قد لا يدعم المزوّد إعادة هذا البرنامج')
            return {'ok': True, 'scope': scope, 'url': url,
                    'title': channel['name'] + ' — ' + program['title'],
                    'key': 'iptv:archive:' + scope + ':' + sid + ':' + program['id']}
        mode = 'now' if path == '/api/epg_now' else 'schedule'
        programs, skipped = _programs(scope, sid, mode, ctx)
        public = [_public(program, channel, now) for program in programs]
        current = next((program for program in public if program['start'] <= now < program['end']), None)
        following = next((program for program in public if program['start'] > now), None)
        return {'ok': True, 'scope': scope, 'channel': channel, 'programs': public,
                'current': current, 'next': following, 'server_time': int(now),
                'skipped': skipped, 'timezone': 'local'}
    except EpgError as error:
        return {'ok': False, 'error': str(error)}
    except Exception:
        # Upstream exceptions often contain a full player_api URL and password.
        return {'ok': False, 'error': 'تعذّر تنفيذ طلب دليل البرامج. أعد المحاولة'}
