/* MyPlyr EPG: loaded as a regular script after the base application. */
(() => {
  'use strict';
  if (document.getElementById('tab-epg')) return;
  const PAGE = 60;
  const state = { selected: null, programs: [], reminders: [], scope: '', generation: 0,
    channelLimit: PAGE, scheduleLimit: PAGE, channels: [], polling: false, opening: false,
    subscriptionEpoch: 0, loadToken: 0, pendingChannelId: null };
  const byId = id => document.getElementById(id);
  const node = (tag, cls, text) => {
    const el = document.createElement(tag);
    if (cls) el.className = cls;
    if (text !== undefined) el.textContent = text;
    return el;
  };
  const button = (text, action, cls = 'btn ghost') => {
    const el = node('button', cls, text); el.type = 'button'; el.onclick = action; return el;
  };
  const normalized = value => String(value || '').normalize('NFKD')
    .replace(/[ًٌٍَُِّْـ]/g, '').replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').toLowerCase();
  const time = stamp => new Date(stamp * 1000).toLocaleTimeString('ar', {hour:'2-digit', minute:'2-digit'});
  const day = stamp => new Date(stamp * 1000).toLocaleDateString('ar', {weekday:'short', month:'short', day:'numeric'});
  const request = async (path, body = {}) => {
    const result = await api(path, body);
    if (!result || result.error || result.ok === false) throw new Error(result?.error || 'تعذّر إكمال الطلب');
    return result;
  };
  const report = error => toast('❌ ' + (error?.message || 'تعذّر إكمال الطلب'));

  const nav = document.querySelector('#tabs');
  const main = document.querySelector('main');
  if (!nav || !main) return;
  const tabButton = button('🗓 دليل البرامج', () => openEpg(), '');
  tabButton.dataset.tab = 'epg';
  nav.insertBefore(tabButton, nav.querySelector('[data-tab="movies"]'));
  const section = node('section', 'tab'); section.id = 'tab-epg'; section.dir = 'rtl';
  section.innerHTML = '<div class="epg-toolbar"><h3 class="sec">🗓 دليل البرامج والأرشيف</h3>' +
    '<button type="button" class="btn ghost" id="epgRefresh">تحديث</button>' +
    '<button type="button" class="btn ghost" id="epgNotifications">إشعارات التذكير</button></div>' +
    '<p class="epg-note">الجدول حسب بيانات المزوّد، والأوقات بتوقيت جهازك. التذكيرات للاشتراك النشط وتعمل أثناء فتح MyPlyr فقط.</p>' +
    '<div id="epgDue" class="epg-due" role="status" aria-live="polite" hidden></div>' +
    '<details class="epg-reminders"><summary>🔔 تذكيراتي <span id="epgReminderCount">0</span></summary><div id="epgReminderList"></div></details>' +
    '<div class="epg-layout"><aside class="epg-channel-pane"><label for="epgSearch">ابحث عن قناة</label>' +
    '<input id="epgSearch" type="search" placeholder="اسم القناة…"><label for="epgCategory">التصنيف</label>' +
    '<select id="epgCategory"><option value="">كل التصنيفات</option></select><p id="epgChannelCount" class="epg-note"></p>' +
    '<div id="epgChannels" class="epg-channels"></div><button type="button" id="epgMoreChannels" class="btn ghost">عرض قنوات أكثر</button></aside>' +
    '<div class="epg-schedule-pane"><div id="epgChannelHeader"></div><div id="epgNowNext" class="epg-now-next"></div>' +
    '<p id="epgStatus" class="epg-note" role="status">اختر قناة لعرض برامجها</p>' +
    '<label class="epg-archive-filter"><input type="checkbox" id="epgArchiveOnly"> البرامج المتاحة في الأرشيف فقط</label>' +
    '<div id="epgSchedule"></div><button type="button" id="epgMoreSchedule" class="btn ghost" hidden>عرض برامج أكثر</button></div></div>';
  main.appendChild(section);
  const banner = node('div', 'epg-floating-reminder'); banner.hidden = true;
  banner.setAttribute('role', 'status'); banner.setAttribute('aria-live', 'polite');
  document.body.appendChild(banner);

  function activate() {
    document.querySelectorAll('#tabs button[data-tab]').forEach(el => el.classList.toggle('active', el === tabButton));
    document.querySelectorAll('main > .tab').forEach(el => el.classList.toggle('active', el === section));
    curTab = 'epg';
  }

  async function openEpg(channelId) {
    activate();
    if (state.opening) { if (channelId) state.pendingChannelId = channelId; return; }
    const loadToken = ++state.loadToken;
    state.opening = true;
    byId('epgStatus').textContent = 'جاري تحميل قنوات الاشتراك النشط…';
    try {
      await ensureData('live');
      if (curTab !== 'epg' || loadToken !== state.loadToken) return;
      state.channels = Array.isArray(DATA.live) ? DATA.live : [];
      const categories = byId('epgCategory'), oldCategory = categories.value;
      categories.replaceChildren(node('option', '', 'كل التصنيفات')); categories.firstChild.value = '';
      for (const category of CATS.live || []) {
        const option = node('option', '', category.name || 'بدون تصنيف'); option.value = category.id;
        categories.appendChild(option);
      }
      categories.value = oldCategory;
      if (categories.selectedIndex < 0) categories.value = '';
      renderChannels();
      await refreshReminders('list');
      if (loadToken !== state.loadToken) return;
      if (!state.channels.length) {
        byId('epgStatus').textContent = 'لم تُحمّل القنوات. تحقّق من اتصال الاشتراك ثم اضغط تحديث.';
        return;
      }
      const selected = state.channels.find(item => String(item.id) === String(channelId || state.selected?.id));
      if (selected) await selectChannel(selected);
      else byId('epgStatus').textContent = 'اختر قناة لعرض برامجها';
    } catch (error) { if (loadToken === state.loadToken) byId('epgStatus').textContent = error.message; }
    finally {
      if (loadToken === state.loadToken) {
        state.opening = false;
        const pending = state.pendingChannelId; state.pendingChannelId = null;
        if (pending) setTimeout(() => { if (loadToken === state.loadToken) openEpg(pending); }, 0);
      }
    }
  }

  function renderChannels() {
    const query = normalized(byId('epgSearch').value), category = byId('epgCategory').value;
    const filtered = state.channels.filter(item => (!category || String(item.cat) === category) && normalized(item.name).includes(query));
    const list = byId('epgChannels'), fragment = document.createDocumentFragment();
    for (const channel of filtered.slice(0, state.channelLimit)) {
      const row = button(channel.name || 'قناة', () => selectChannel(channel), 'epg-channel');
      row.classList.toggle('selected', String(channel.id) === String(state.selected?.id));
      row.setAttribute('aria-pressed', row.classList.contains('selected') ? 'true' : 'false');
      if (Number(channel.tv_archive) && Number(channel.tv_archive_duration) > 0) {
        row.appendChild(node('small', '', 'أرشيف ' + Number(channel.tv_archive_duration) + ' يوم'));
      }
      fragment.appendChild(row);
    }
    list.replaceChildren(fragment);
    byId('epgChannelCount').textContent = filtered.length + ' قناة • المعروض ' + Math.min(filtered.length, state.channelLimit);
    byId('epgMoreChannels').hidden = state.channelLimit >= filtered.length;
  }

  function nowNext(data) {
    const box = byId('epgNowNext'); box.replaceChildren();
    for (const [label, program] of [['الآن', data.current], ['التالي', data.next]]) {
      const card = node('div', 'epg-now-card'); card.appendChild(node('span', 'epg-note', label));
      card.appendChild(node('strong', '', program?.title || 'لا توجد بيانات'));
      if (program) card.appendChild(node('span', 'epg-note', time(program.start) + ' – ' + time(program.end)));
      box.appendChild(card);
    }
  }

  async function selectChannel(channel) {
    const generation = ++state.generation;
    state.selected = channel; state.programs = []; state.scheduleLimit = PAGE;
    renderChannels();
    const heading = byId('epgChannelHeader'); heading.replaceChildren(node('h3', '', channel.name || 'قناة'));
    heading.appendChild(button('▶ البث المباشر', () => {
      Promise.resolve(openItem('live', channel)).catch(report);
    }));
    byId('epgSchedule').replaceChildren(); byId('epgNowNext').replaceChildren();
    byId('epgMoreSchedule').hidden = true;
    byId('epgStatus').textContent = 'جاري تحميل البرنامج الحالي والتالي…';
    const body = {stream_id: channel.id};
    let brief = null;
    try {
      brief = await request('/api/epg_now', body);
      if (generation !== state.generation) return;
      state.scope = brief.scope; nowNext(brief);
      byId('epgStatus').textContent = 'جاري تحميل الجدول…';
    } catch (error) {
      if (generation !== state.generation) return;
      byId('epgStatus').textContent = error.message;
    }
    try {
      const schedule = await request('/api/epg_schedule', body);
      if (generation !== state.generation) return;
      state.scope = schedule.scope; state.programs = schedule.programs || [];
      if (!brief?.current && !brief?.next) nowNext(schedule);
      const archive = schedule.channel.archive && schedule.channel.archive_days > 0;
      byId('epgStatus').textContent = (state.programs.length ? state.programs.length + ' برنامج' : 'المزوّد لا يوفّر جدولاً لهذه القناة') +
        (archive ? ' • أرشيف حتى ' + schedule.channel.archive_days + ' يوم حسب المزوّد' : ' • لا يوجد أرشيف معلن للقناة') +
        (schedule.skipped ? ' • أُخفيت بيانات بتوقيت غير صالح أو غير محدد' : '');
      renderSchedule();
    } catch (error) {
      if (generation !== state.generation) return;
      if (brief) { state.programs = brief.programs || []; renderSchedule(); }
      byId('epgStatus').textContent = error.message + (brief?.programs?.length ? ' • عُرض الجدول المختصر المتاح' : '');
    }
  }

  function renderSchedule() {
    const filtered = state.programs.filter(program => !byId('epgArchiveOnly').checked || program.archive_available);
    const fragment = document.createDocumentFragment(), now = Date.now() / 1000;
    let previousDay = '';
    for (const program of filtered.slice(0, state.scheduleLimit)) {
      const date = day(program.start);
      if (date !== previousDay) { fragment.appendChild(node('h4', 'epg-day', date)); previousDay = date; }
      const row = node('article', 'epg-program');
      row.classList.toggle('epg-current', program.start <= now && program.end > now);
      const times = node('div', 'epg-program-time', time(program.start) + ' – ' + time(program.end));
      row.appendChild(times);
      const info = node('div', 'epg-program-info'); info.appendChild(node('strong', '', program.title));
      if (program.description) {
        const details = node('details', 'epg-description'); details.appendChild(node('summary', '', 'وصف البرنامج'));
        details.appendChild(node('p', '', program.description)); info.appendChild(details);
      }
      row.appendChild(info);
      const actions = node('div', 'epg-program-actions');
      if (program.archive_available) actions.appendChild(button('↶ إعادة من الأرشيف', event => playArchive(program, event.currentTarget)));
      if (program.start > now) {
        const exists = state.reminders.some(reminder => reminder.id === program.id);
        actions.appendChild(button(exists ? '🔕 إلغاء التذكير' : '🔔 ذكّرني', event => toggleReminder(program, exists, event.currentTarget)));
      } else if (program.start <= now && program.end > now) actions.appendChild(node('span', 'epg-live-label', 'يعرض الآن'));
      row.appendChild(actions); fragment.appendChild(row);
    }
    if (!filtered.length) fragment.appendChild(node('div', 'empty', byId('epgArchiveOnly').checked ? 'لا توجد برامج متاحة في الأرشيف ضمن هذا الجدول' : 'لا توجد برامج متاحة'));
    byId('epgSchedule').replaceChildren(fragment);
    byId('epgMoreSchedule').hidden = state.scheduleLimit >= filtered.length;
  }

  async function playArchive(program, control) {
    const channel = state.selected, generation = state.generation;
    if (!channel) return;
    control.disabled = true;
    try {
      const playback = await request('/api/epg_archive', {stream_id: channel.id, program_id: program.id});
      if (generation !== state.generation) return;
      startStream(playback.url, playback.title, {live:false, titleKey:playback.key, key:playback.key});
    } catch (error) { report(error); }
    finally { control.disabled = false; }
  }

  async function toggleReminder(program, exists, control) {
    const generation = state.generation, channel = state.selected;
    if (!channel) return;
    control.disabled = true;
    try {
      const result = await request('/api/epg_reminders', {action: exists ? 'remove' : 'add', stream_id: channel.id, program_id: program.id});
      if (generation !== state.generation) return;
      state.reminders = result.reminders || []; renderReminders(); renderSchedule();
      toast(exists ? 'تم إلغاء التذكير' : 'تم حفظ التذكير — اترك MyPlyr مفتوحاً');
    } catch (error) { report(error); }
    finally { control.disabled = false; }
  }

  function renderReminders() {
    const list = byId('epgReminderList'); list.replaceChildren();
    const upcoming = state.reminders.filter(item => item.end > Date.now() / 1000);
    byId('epgReminderCount').textContent = upcoming.length;
    for (const reminder of upcoming) {
      const row = node('div', 'epg-reminder-row');
      row.appendChild(node('span', '', reminder.channel + ' — ' + reminder.title + ' • ' + day(reminder.start) + ' ' + time(reminder.start)));
      row.appendChild(button('إلغاء', async () => {
        try { await request('/api/epg_reminders', {action:'remove', program_id:reminder.id}); await refreshReminders('list'); renderSchedule(); }
        catch (error) { report(error); }
      }));
      list.appendChild(row);
    }
    if (!upcoming.length) list.appendChild(node('p', 'epg-note', 'لا توجد تذكيرات قادمة لهذا الاشتراك'));
  }

  function notify(reminder) {
    const text = 'بدأ الآن: ' + reminder.title + ' — ' + reminder.channel;
    toast('🔔 ' + text);
    banner.replaceChildren(node('strong', '', '🔔 ' + text));
    banner.appendChild(button('افتح الدليل', () => { banner.hidden = true; openEpg(reminder.stream_id); }));
    banner.appendChild(button('إخفاء', () => { banner.hidden = true; }));
    banner.hidden = false;
    if ('Notification' in window && Notification.permission === 'granted') {
      try { const notification = new Notification('MyPlyr — تذكير برنامج', {body:text, tag:'epg-' + reminder.id});
        notification.onclick = () => { window.focus(); openEpg(reminder.stream_id); notification.close(); }; }
      catch (_) { /* In-app banner remains available in desktop hosts without Notifications. */ }
    }
  }

  async function refreshReminders(action) {
    if (state.polling) return;
    state.polling = true;
    const epoch = state.subscriptionEpoch;
    try {
      const result = await request('/api/epg_reminders', {action});
      if (epoch !== state.subscriptionEpoch) return;
      state.reminders = result.reminders || []; renderReminders();
      for (const reminder of result.due || []) notify(reminder);
    } finally { state.polling = false; }
  }

  byId('epgRefresh').onclick = () => openEpg();
  byId('epgSearch').oninput = () => { state.channelLimit = PAGE; renderChannels(); };
  byId('epgCategory').onchange = () => { state.channelLimit = PAGE; renderChannels(); };
  byId('epgMoreChannels').onclick = () => { state.channelLimit += PAGE; renderChannels(); };
  byId('epgMoreSchedule').onclick = () => { state.scheduleLimit += PAGE; renderSchedule(); };
  byId('epgArchiveOnly').onchange = () => { state.scheduleLimit = PAGE; renderSchedule(); };
  byId('epgNotifications').onclick = async () => {
    if (!('Notification' in window)) return toast('تظهر التذكيرات داخل MyPlyr أثناء فتحه');
    try {
      const permission = await Notification.requestPermission();
      toast(permission === 'granted' ? 'تم تفعيل الإشعارات أثناء فتح MyPlyr' : 'ستظهر التذكيرات داخل MyPlyr أثناء فتحه');
    } catch (_) { toast('ستظهر التذكيرات داخل MyPlyr أثناء فتحه'); }
  };
  function clearEpgView() {
    state.generation++; state.subscriptionEpoch++; state.loadToken++; state.opening = false; state.pendingChannelId = null;
    state.selected = null; state.channels = []; state.programs = []; state.reminders = []; state.scope = '';
    byId('epgSchedule').replaceChildren(); byId('epgNowNext').replaceChildren(); byId('epgChannelHeader').replaceChildren();
    byId('epgStatus').textContent = 'افتح الدليل أو اضغط تحديث لتحميل قنوات الاشتراك النشط';
    byId('epgMoreSchedule').hidden = true;
    renderChannels(); renderReminders(); banner.hidden = true;
  }
  const reset = resetIptvData;
  resetIptvData = function(...args) {
    clearEpgView();
    const result = reset.apply(this, args), epoch = state.subscriptionEpoch;
    if (curTab === 'epg') setTimeout(() => { if (epoch === state.subscriptionEpoch) openEpg(); }, 0);
    return result;
  };
  window.addEventListener('myplyr:backup-restored', clearEpgView);
  window.MyPlyrEPG = {open:openEpg, refresh:() => openEpg()};
  setTimeout(() => refreshReminders('poll').catch(() => {}), 1000);
  setInterval(() => refreshReminders('poll').catch(() => {}), 20000);
  setInterval(async () => {
    const channel = state.selected, generation = state.generation;
    if (curTab !== 'epg' || !channel || state.opening) return;
    try {
      const result = await request('/api/epg_now', {stream_id:channel.id});
      if (generation === state.generation) nowNext(result);
    } catch (_) { /* Keep the available schedule visible during a provider outage. */ }
  }, 60000);
})();
