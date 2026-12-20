/* Password protected backup UI; loaded as a regular script after the main UI. */
(() => {
  'use strict';
  const MAX_BYTES = 7 * 1024 * 1024;
  const settingKeys = ['myplyr_sub_style', 'myplyr_sub_line', 'myplyr_sub_bot',
    'myplyr_hide_bar', 'myplyr_audio_boost', 'myplyr_autoplay'];
  let preview = null, expiryTimer = null, busy = false;
  const byId = id => document.getElementById(id);
  function localSettings() {
    const values = {};
    try {
      for (const key of settingKeys) {
        const value = localStorage.getItem(key);
        if (value !== null) values[key] = value;
      }
    } catch (_) { /* Storage can be disabled in a browser profile. */ }
    return values;
  }
  function message(text, failed = false) {
    const status = byId('backupStatus');
    status.textContent = text;
    status.classList.toggle('backup-error', failed);
  }
  function resetPreview() {
    preview = null;
    clearTimeout(expiryTimer);
    byId('backupPreview').hidden = true;
    byId('backupConsent').checked = false;
  }
  function setBusy(value) {
    busy = value;
    byId('backupCard').setAttribute('aria-busy', String(value));
    byId('backupCard').querySelectorAll('input, button').forEach(el => { el.disabled = value; });
  }
  function summary(counts) {
    const box = byId('backupCounts');
    box.replaceChildren();
    const fields = [['subscriptions', 'الاشتراكات'], ['favorites', 'المفضلة'],
      ['positions', 'مواضع المشاهدة'], ['history', 'سجل المشاهدة'],
      ['playlist', 'عناصر قائمة التشغيل'], ['settings', 'الإعدادات'], ['reminders', 'تذكيرات البرامج']];
    for (const [key, label] of fields) {
      const cell = document.createElement('div');
      const number = document.createElement('strong');
      const text = document.createElement('span');
      number.textContent = String(Number(counts[key]) || 0);
      text.textContent = label;
      cell.append(number, text);
      box.appendChild(cell);
    }
  }
  async function request(path, body) {
    const result = await api(path, body);
    if (!result || !result.ok) {
      const error = new Error(result && result.error || 'تعذّر الاتصال بالتطبيق. حاول مرة أخرى.');
      error.code = result && result.code;
      throw error;
    }
    return result;
  }
  function fileBase64(file) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result).split(',')[1] || '');
      reader.onerror = () => reject(new Error('تعذّرت قراءة ملف النسخة.'));
      reader.readAsDataURL(file);
    });
  }
  async function exportBackup(event) {
    event.preventDefault();
    if (busy) return;
    const password = byId('backupExportPassword').value;
    if (password.length < 8) return message('استخدم كلمة مرور من 8 أحرف على الأقل.', true);
    if (password !== byId('backupExportConfirm').value) return message('كلمتا المرور غير متطابقتين.', true);
    setBusy(true);
    message('جارٍ تشفير النسخة وتجهيز الملف…');
    try {
      const result = await request('/api/backup_export', {password, browser_settings: localSettings()});
      const decoded = atob(result.data);
      const bytes = new Uint8Array(decoded.length);
      for (let i = 0; i < decoded.length; i++) bytes[i] = decoded.charCodeAt(i);
      const url = URL.createObjectURL(new Blob([bytes], {type: 'application/octet-stream'}));
      const link = document.createElement('a');
      link.href = url;
      link.download = result.filename || 'MyPlyr.myplyrbak';
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 60000);
      message('جُهّز ملف النسخة المشفّر للحفظ. احتفظ بكلمة المرور؛ لا يمكن استعادتها إذا فُقدت.');
      byId('backupExportPassword').value = '';
      byId('backupExportConfirm').value = '';
    } catch (error) {
      message(error.message || 'تعذّر إنشاء النسخة.', true);
    } finally { setBusy(false); }
  }
  async function previewBackup(event) {
    event.preventDefault();
    if (busy) return;
    resetPreview();
    const file = byId('backupFile').files[0];
    const password = byId('backupImportPassword').value;
    if (!file) return message('اختر ملف النسخة أولًا.', true);
    if (!file.size || file.size > MAX_BYTES) return message('الملف فارغ أو أكبر من الحد المسموح (7 ميغابايت).', true);
    if (password.length < 8) return message('اكتب كلمة مرور النسخة (8 أحرف على الأقل).', true);
    setBusy(true);
    message('جارٍ فتح النسخة والتحقق من سلامتها…');
    try {
      const data = await fileBase64(file);
      const result = await request('/api/backup_preview', {password, data});
      preview = {token: result.token, expires: Date.now() + result.expires_in * 1000};
      summary(result.summary || {});
      const date = new Date(result.created_at);
      byId('backupCreated').textContent = Number.isNaN(date.getTime()) ? '' : 'تاريخ النسخة: ' + date.toLocaleString('ar-SA');
      byId('backupWarnings').replaceChildren();
      for (const text of result.warnings || []) {
        const line = document.createElement('p');
        line.textContent = text;
        byId('backupWarnings').appendChild(line);
      }
      byId('backupPreview').hidden = false;
      byId('backupImportPassword').value = '';
      byId('backupModeMerge').checked = true;
      message('النسخة سليمة. راجع الملخص واختر الدمج أو الاستبدال ثم أكّد الاستعادة. المعاينة صالحة لخمس دقائق.');
      expiryTimer = setTimeout(() => {
        if (busy) return;
        resetPreview();
        message('انتهت صلاحية المعاينة. أدخل كلمة المرور وأعد المعاينة.', true);
      }, result.expires_in * 1000);
    } catch (error) {
      message(error.message || 'تعذّرت معاينة النسخة.', true);
    } finally { setBusy(false); }
  }
  async function refreshLocalState(result) {
    // No reload/ensureData/provider probe: restored subscriptions remain offline
    // until the user deliberately opens a library or checks a subscription.
    try {
      if (result.mode === 'replace') for (const key of settingKeys) localStorage.removeItem(key);
      for (const [key, value] of Object.entries(result.browser_settings || {})) {
        if (settingKeys.includes(key)) localStorage.setItem(key, value);
      }
      localStorage.removeItem('myplyr_fav');
    } catch (_) { /* The server state remains committed when local storage fails. */ }
    if (typeof DATA !== 'undefined') for (const key of Object.keys(DATA)) DATA[key] = [];
    if (typeof CATS !== 'undefined') for (const key of Object.keys(CATS)) CATS[key] = [];
    if (typeof catSel !== 'undefined') for (const key of Object.keys(catSel)) catSel[key] = '';
    if (typeof _favCache !== 'undefined') _favCache = {};
    if (typeof SUBEDIT !== 'undefined') SUBEDIT = null;
    document.querySelectorAll('#liveGrid, #moviesGrid, #seriesGrid, #favGrid, #historyRows, #homeHistory').forEach(el => el.replaceChildren());
    const favorites = await api('/api/get_fav', {});
    if (favorites && favorites.fav && typeof _favCache !== 'undefined') {
      _favCache = favorites.fav;
      try { localStorage.setItem('myplyr_fav', JSON.stringify(favorites.fav)); } catch (_) {}
    }
    if (typeof loadSubs === 'function') await loadSubs();
    if (typeof newSubForm === 'function') newSubForm();
    const savedPlaylist = await api('/api/playlist_get', {});
    if (typeof playlist !== 'undefined') playlist = savedPlaylist.items || [];
    if (typeof curPlayIndex !== 'undefined') curPlayIndex = -1;
    if (byId('playlistItems')) byId('playlistItems').replaceChildren();
    if (byId('plCount')) byId('plCount').textContent = String((savedPlaylist.items || []).length);
    window.dispatchEvent(new CustomEvent('myplyr:backup-restored', {detail: {mode: result.mode}}));
  }
  async function restoreBackup() {
    if (busy) return;
    if (!preview || preview.expires <= Date.now()) {
      resetPreview();
      return message('أعد معاينة النسخة قبل الاستعادة.', true);
    }
    if (!byId('backupConsent').checked) return message('اقرأ تنبيه الاستعادة وضع علامة الموافقة أولًا.', true);
    const mode = byId('backupModeReplace').checked ? 'replace' : 'merge';
    const text = mode === 'replace'
      ? 'سيُستبدل محتوى الاشتراكات والمفضلة والسجل وقائمة التشغيل بالنسخة. هل تريد المتابعة؟'
      : 'سيُدمج محتوى النسخة مع بياناتك الحالية. هل تريد المتابعة؟';
    if (!window.confirm(text)) return;
    const player = byId('player');
    if (player && player.classList.contains('open')) {
      return message('أغلق المشغّل أولًا حتى تتوقف كتابة مواضع المشاهدة، ثم أعد الاستعادة.', true);
    }
    setBusy(true);
    message('جارٍ حفظ نسخة رجوع وتطبيق الاستعادة…');
    try {
      const result = await request('/api/backup_restore', {token: preview.token, mode, browser_settings: localSettings()});
      resetPreview();
      let refreshWarning = '';
      try { await refreshLocalState(result); } catch (_) { refreshWarning = ' أعد تشغيل التطبيق لتحديث الواجهة.'; }
      byId('backupFile').value = '';
      message('تمت الاستعادة. نسخة الرجوع المشفّرة محفوظة في مجلد backups ببيانات التطبيق باسم ' + result.snapshot +
        ' وبكلمة مرور النسخة المستوردة نفسها. أعد تشغيل التطبيق لتطبيق إعدادات المشغّل.' + refreshWarning + (result.warning ? ' ' + result.warning : ''));
      if (typeof toast === 'function') toast('تمت استعادة النسخة ✅');
    } catch (error) {
      if (error.code !== 'downloads_active') resetPreview();
      message(error.message || 'تعذّرت الاستعادة.', true);
    } finally { setBusy(false); }
  }
  function mount() {
    const section = byId('tab-settings');
    if (!section || byId('backupCard')) return;
    const card = document.createElement('section');
    card.id = 'backupCard';
    card.className = 'backup-card';
    card.setAttribute('aria-labelledby', 'backupTitle');
    card.innerHTML = [
      '<h3 id="backupTitle">🔐 نسخة احتياطية مشفّرة</h3>',
      '<p class="backup-hint">احفظ اشتراكاتك والمفضلة ومواضع المشاهدة والسجل وقائمة التشغيل والإعدادات في ملف محمي بكلمة مرور. احتفظ بالملف وكلمة المرور في مكان آمن.</p>',
      '<form id="backupExportForm" class="backup-form">',
      '<h4>تصدير نسخة</h4>',
      '<label for="backupExportPassword">كلمة مرور جديدة للنسخة</label>',
      '<input id="backupExportPassword" type="password" minlength="8" maxlength="1024" autocomplete="new-password" required placeholder="8 أحرف على الأقل">',
      '<label for="backupExportConfirm">تأكيد كلمة المرور</label>',
      '<input id="backupExportConfirm" type="password" minlength="8" maxlength="1024" autocomplete="new-password" required>',
      '<button class="btn" type="submit">حفظ نسخة مشفّرة</button></form>',
      '<form id="backupImportForm" class="backup-form">',
      '<h4>استيراد نسخة</h4>',
      '<label for="backupFile">ملف النسخة (حتى 7 ميغابايت)</label>',
      '<input id="backupFile" type="file" accept=".myplyrbak,.json,application/octet-stream,application/json" required>',
      '<label for="backupImportPassword">كلمة مرور النسخة</label>',
      '<input id="backupImportPassword" type="password" minlength="8" maxlength="1024" autocomplete="off" required>',
      '<button class="btn ghost" type="submit">فحص ومعاينة النسخة</button></form>',
      '<div id="backupPreview" class="backup-preview" hidden>',
      '<h4>ملخص النسخة</h4><p id="backupCreated" class="backup-hint"></p>',
      '<div id="backupCounts" class="backup-counts"></div><div id="backupWarnings" class="backup-hint"></div>',
      '<fieldset class="backup-modes"><legend>طريقة الاستعادة</legend>',
      '<label><input id="backupModeMerge" type="radio" name="backupMode" value="merge" checked> دمج مع بياناتي الحالية (موصى به)</label>',
      '<label><input id="backupModeReplace" type="radio" name="backupMode" value="replace"> استبدال بياناتي بمحتوى النسخة</label></fieldset>',
      '<label class="backup-consent"><input id="backupConsent" type="checkbox"> أفهم طريقة الاستعادة المختارة. ستُحفظ نسخة رجوع مشفّرة قبل التغيير.</label>',
      '<button id="backupRestore" class="btn" type="button">تأكيد الاستعادة</button></div>',
      '<p id="backupStatus" class="backup-status" role="status" aria-live="polite"></p>'
    ].join('');
    const container = section.querySelector(':scope > div') || section;
    container.prepend(card);
    byId('backupExportForm').addEventListener('submit', exportBackup);
    byId('backupImportForm').addEventListener('submit', previewBackup);
    byId('backupRestore').addEventListener('click', restoreBackup);
    byId('backupFile').addEventListener('change', resetPreview);
    byId('backupImportPassword').addEventListener('input', resetPreview);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount, {once: true});
  else mount();
})();
