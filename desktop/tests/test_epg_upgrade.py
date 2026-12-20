"""Isolated EPG/archives tests: no app import, files, network or real credentials."""
import base64
from copy import deepcopy
from datetime import datetime, timedelta, timezone
import json
import threading
import unittest
from unittest.mock import Mock

import myplyr_epg as epg


NOW = int(datetime(2026, 11, 19, 12, 0, tzinfo=timezone.utc).timestamp())


def row(start=NOW - 3600, end=NOW - 1800, title='News', **extra):
    result = {'title': title, 'start_timestamp': str(start), 'stop_timestamp': str(end),
              'start': datetime.fromtimestamp(start, timezone(timedelta(hours=3))).strftime('%Y-%m-%d %H:%M:%S'),
              'end': datetime.fromtimestamp(end, timezone(timedelta(hours=3))).strftime('%Y-%m-%d %H:%M:%S')}
    result.update(extra)
    return result


class EpgTests(unittest.TestCase):
    def setUp(self):
        epg.clear_cache()
        self.now = NOW
        self.sub = {'name': 'Test account', 'host': 'media.invalid:8080',
                    'hosts': ['media.invalid:8080', 'mirror.invalid'],
                    'user': 'fixture-user', 'pass': 'fixture-password'}
        self.state = {'unrelated': {'keep': True}}
        self.rows = [row(), row(NOW - 60, NOW + 600, 'Current'),
                     row(NOW + 600, NOW + 1200, 'Next')]
        self.call = Mock(side_effect=lambda *a, **kw: {'epg_listings': deepcopy(self.rows)})
        self.prepare = Mock(return_value={'url': '/epg-media/' + 'a' * 32, 'live': False})
        self.ctx = {'active_sub': lambda: deepcopy(self.sub),
                    'get_creds': lambda: (self.sub['user'], self.sub['pass']),
                    'load_state': lambda: deepcopy(self.state),
                    'save_state': self.save,
                    'xtream_call': self.call, 'epg_start_archive': self.prepare,
                    '_state_lock': threading.RLock(), '_epg_now': lambda: self.now}
        self.channels = [{'stream_id': 12, 'name': 'Test channel', 'tv_archive': 1,
                          'tv_archive_duration': 3, 'epg_channel_id': 'test.epg'},
                         {'stream_id': 13, 'name': 'No archive', 'tv_archive': 0,
                          'tv_archive_duration': 3}]
        self.register()

    def save(self, state):
        self.state = deepcopy(state)

    def register(self):
        epg.register_channels(deepcopy(self.channels), self.ctx)

    def request(self, path='epg_schedule', **body):
        if path != 'epg_reminders':
            body.setdefault('stream_id', 12)
        return epg.handle_api('/api/' + path, body, self.ctx)

    def schedule(self):
        result = self.request()
        self.assertTrue(result['ok'], result)
        return result

    def test_short_epg_current_next_and_bounded_timeout(self):
        result = self.request('epg_now')
        self.assertTrue(result['ok'])
        self.assertEqual(result['current']['title'], 'Current')
        self.assertEqual(result['next']['title'], 'Next')
        self.call.assert_called_once_with('get_short_epg', {'stream_id': '12', 'limit': 8}, timeout=8)
        self.assertEqual(result['server_time'], NOW)

    def test_schedule_uses_simple_table_and_hides_private_fields(self):
        result = self.schedule()
        self.call.assert_called_once_with('get_simple_data_table', {'stream_id': '12'}, timeout=8)
        self.assertEqual(len(result['programs']), 3)
        self.assertTrue(result['programs'][0]['archive_available'])
        self.assertFalse(any(key.startswith('_') for key in result['programs'][0]))

    def test_arabic_base64_plain_text_and_markup(self):
        title = base64.b64encode('برنامج عربي'.encode()).decode()
        description = base64.b64encode('<b>وصف</b> &amp; نص'.encode()).decode()
        self.rows = [row(title=title, description=description), row(NOW, NOW + 60, 'Live News!')]
        programs = self.schedule()['programs']
        self.assertEqual(programs[0]['title'], 'برنامج عربي')
        self.assertEqual(programs[0]['description'], 'وصف & نص')
        self.assertEqual(programs[1]['title'], 'Live News!')

    def test_epoch_milliseconds_and_offset_dates(self):
        self.rows = [row(start_timestamp=(NOW - 3600) * 1000, stop_timestamp=(NOW - 1800) * 1000),
                     {'title': 'ISO', 'start': '2026-11-19T15:00:00+03:00',
                      'end': '2026-11-19T15:30:00+03:00'}]
        programs = self.schedule()['programs']
        self.assertEqual(programs[0]['start'], NOW - 3600)
        self.assertEqual(programs[1]['start'], NOW)

    def test_naive_provider_times_use_inferred_offset(self):
        self.rows = [row(), {'title': 'Inferred', 'start': '2026-11-19 15:00:00',
                             'end': '2026-11-19 15:30:00'}]
        self.assertEqual(self.schedule()['programs'][1]['start'], NOW)

    def test_unknown_naive_timezone_and_bad_rows_are_skipped(self):
        self.rows = [{'title': 'Unknown', 'start': '2026-11-19 15:00:00',
                      'end': '2026-11-19 15:30:00'}, row(end=NOW - 7200), None]
        result = self.schedule()
        self.assertEqual(result['programs'], [])
        self.assertEqual(result['skipped'], 3)

    def test_archive_uses_provider_walltime_and_local_token_only(self):
        program = self.schedule()['programs'][0]
        result = self.request('epg_archive', program_id=program['id'])
        self.assertTrue(result['ok'], result)
        source = self.prepare.call_args.args[0]
        self.assertEqual(source, 'http://media.invalid:8080/timeshift/fixture-user/fixture-password/30/2026-11-19:14-00/12.ts')
        self.assertEqual(result['url'], '/epg-media/' + 'a' * 32)
        serialized = json.dumps(result)
        self.assertNotIn('fixture-password', serialized)
        self.assertNotIn('fixture-user', serialized)

    def test_archive_credentials_are_url_escaped(self):
        self.sub['user'], self.sub['pass'] = 'user/name', 'pass?# word'
        self.register()
        pid = self.schedule()['programs'][0]['id']
        self.assertTrue(self.request('epg_archive', program_id=pid)['ok'])
        source = self.prepare.call_args.args[0]
        self.assertIn('/user%2Fname/pass%3F%23%20word/', source)

    def test_archive_denied_for_live_future_expired_or_disabled_program(self):
        self.rows = [row(NOW - 4 * 86400, NOW - 4 * 86400 + 60),
                     row(has_archive=0), row(NOW - 60, NOW + 600, 'Current'),
                     row(NOW + 600, NOW + 1200, 'Future')]
        for program in self.schedule()['programs']:
            self.assertFalse(program['archive_available'])
            result = self.request('epg_archive', program_id=program['id'], tv_archive=1, archive_days=365)
            self.assertFalse(result['ok'])
        self.prepare.assert_not_called()

    def test_archive_requires_catalog_flag_and_registered_program(self):
        result = self.request(stream_id=13)
        self.assertTrue(result['ok'])
        pid = result['programs'][0]['id']
        self.assertFalse(self.request('epg_archive', stream_id=13, program_id=pid, tv_archive=1)['ok'])
        self.assertFalse(self.request('epg_archive', program_id='f' * 24)['ok'])
        self.prepare.assert_not_called()

    def test_archive_revalidates_window_at_playback_time(self):
        pid = self.schedule()['programs'][0]['id']
        self.channels[0]['tv_archive_duration'] = 0
        self.register()
        self.assertFalse(self.request('epg_archive', program_id=pid)['ok'])
        self.prepare.assert_not_called()

    def test_archive_never_returns_unsafe_url_or_exception_credentials(self):
        pid = self.schedule()['programs'][0]['id']
        self.prepare.return_value = {'url': 'http://media.invalid/fixture-password'}
        result = self.request('epg_archive', program_id=pid)
        self.assertFalse(result['ok'])
        self.assertNotIn('fixture-password', json.dumps(result))
        self.prepare.side_effect = RuntimeError('http://media.invalid/fixture-password')
        self.assertNotIn('fixture-password', json.dumps(self.request('epg_archive', program_id=pid)))

    def test_epg_cache_is_per_credentials_and_expires(self):
        first = self.schedule()
        self.schedule()
        self.assertEqual(self.call.call_count, 1)
        self.sub['pass'] = 'other-fixture-password'
        self.register()
        second = self.schedule()
        self.assertNotEqual(first['scope'], second['scope'])
        self.assertEqual(self.call.call_count, 2)
        self.now += 121
        self.schedule()
        self.assertEqual(self.call.call_count, 3)

    def test_mirror_failover_preserves_scope(self):
        first = self.schedule()
        self.sub['host'] = 'mirror.invalid'
        second = self.schedule()
        self.assertEqual(first['scope'], second['scope'])
        self.assertEqual(self.call.call_count, 1)

    def test_sub_change_during_provider_call_discards_response(self):
        def changed(*args, **kwargs):
            self.sub['user'] = 'different-fixture-user'
            return {'epg_listings': deepcopy(self.rows)}
        self.call.side_effect = changed
        result = self.request()
        self.assertFalse(result['ok'])
        self.assertNotIn('programs', result)

    def test_provider_failure_is_sanitized(self):
        self.call.side_effect = RuntimeError('player_api.php?password=fixture-password')
        result = self.request()
        self.assertFalse(result['ok'])
        self.assertNotIn('fixture-password', json.dumps(result))

    def test_reminders_persist_idempotently_and_preserve_unrelated_state(self):
        pid = self.schedule()['next']['id']
        for _ in range(2):
            result = self.request('epg_reminders', action='add', stream_id=12, program_id=pid)
            self.assertTrue(result['ok'], result)
        self.assertEqual(len(result['reminders']), 1)
        self.assertEqual(self.state['unrelated'], {'keep': True})
        epg.clear_cache()
        listed = self.request('epg_reminders', action='list')
        self.assertEqual(listed['reminders'][0]['id'], pid)
        self.assertTrue(listed['running_only'])

    def test_reminders_fire_once_without_network(self):
        pid = self.schedule()['next']['id']
        self.request('epg_reminders', action='add', stream_id=12, program_id=pid)
        self.call.reset_mock()
        self.now += 620
        self.assertEqual(len(self.request('epg_reminders', action='poll')['due']), 1)
        self.assertEqual(self.request('epg_reminders', action='poll')['due'], [])
        self.call.assert_not_called()
        self.prepare.assert_not_called()

    def test_missed_reminder_is_not_claimed_to_have_started_now(self):
        pid = self.schedule()['next']['id']
        self.request('epg_reminders', action='add', stream_id=12, program_id=pid)
        self.now += 1000
        self.assertEqual(self.request('epg_reminders', action='poll')['due'], [])

    def test_reminders_are_subscription_scoped_and_removable(self):
        pid = self.schedule()['next']['id']
        self.request('epg_reminders', action='add', stream_id=12, program_id=pid)
        self.sub['user'] = 'other-fixture-user'
        self.assertEqual(self.request('epg_reminders')['reminders'], [])
        self.sub['user'] = 'fixture-user'
        result = self.request('epg_reminders', action='remove', program_id=pid)
        self.assertEqual(result['reminders'], [])

    def test_current_program_cannot_create_reminder(self):
        pid = self.schedule()['current']['id']
        self.assertFalse(self.request('epg_reminders', action='add', stream_id=12, program_id=pid)['ok'])
        self.assertNotIn('epg_reminders', self.state)

    def test_imported_reminder_shape_is_bounded_and_sanitized(self):
        scope = self.schedule()['scope']
        self.state['epg_reminders'] = {scope: [None, {'id':'x', 'start':float('inf'), 'end':float('inf')},
            {'id':'b' * 24, 'stream_id':'12', 'title':'<b>Safe</b>', 'channel':'Test',
             'start':NOW + 20, 'end':NOW + 80, 'credential':'must not leak'}]}
        result = self.request('epg_reminders')
        self.assertEqual(len(result['reminders']), 1)
        self.assertEqual(result['reminders'][0]['title'], 'Safe')
        self.assertNotIn('credential', json.dumps(result))

    def test_unknown_routes_invalid_ids_and_unregistered_channels_do_not_fetch(self):
        self.assertIsNone(epg.handle_api('/api/other', {}, self.ctx))
        for sid in ('../12', None, 0, 999):
            self.assertFalse(self.request(stream_id=sid)['ok'])
        self.call.assert_not_called()
        self.assertFalse(epg.handle_api('/api/epg_now', [], self.ctx)['ok'])


if __name__ == '__main__':
    unittest.main()
