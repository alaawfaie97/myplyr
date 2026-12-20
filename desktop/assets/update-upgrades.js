(() => {
  'use strict';
  const host = document.querySelector('#tab-settings > div');
  if (!host) return;
  const panel = document.createElement('div');
  panel.className = 'app-update-card';
  panel.innerHTML = '<h3>تحديث MyPlyr</h3><p class="update-help">افحص الإصدارات من مصدر التحديثات، أو افتح ملف إصدار محفوظاً على جهازك.</p><label for="appUpdateSource">مصدر التحديثات</label><input id="appUpdateSource" type="url" dir="ltr" placeholder="https://…/release.json" autocomplete="off"><div class="update-actions"><button class="btn ghost" id="appUpdateSave">حفظ المصدر</button><button class="btn" id="appUpdateCheck">فحص الإصدار</button><button class="btn ghost" id="appUpdateImport">فتح ملف إصدار</button></div><input id="appUpdateManifest" type="file" accept=".json,application/json" hidden><p id="appUpdateMessage" role="status" aria-live="polite"></p><ul id="appUpdateNotes"></ul><div class="update-actions" id="appUpdateStage" hidden><button class="btn" id="appUpdateDownload">تنزيل التحديث</button><button class="btn ghost" id="appUpdateLocal">اختيار المُثبّت من الجهاز</button></div><div id="appUpdateProgress" hidden><progress max="100" value="0"></progress><span></span></div><div id="appUpdateHistory"></div>';
  host.appendChild(panel);
  const el = id => document.getElementById(id);
  const message = text => { el('appUpdateMessage').textContent = text; };
  let polling = false;
  async function call(route, body = {}) {
    const result = await api('/api/app_update_' + route, body);
    if (!result || !result.ok) throw new Error(result && result.error || 'تعذّر تنفيذ الطلب');
    return result;
  }
  function showRelease(data) {
    el('appUpdateNotes').replaceChildren();
    for (const note of data.release.notes) {
      const li = document.createElement('li'); li.textContent = note; el('appUpdateNotes').appendChild(li);
    }
    message(data.available ? 'متوفر إصدار ' + data.release.version : 'الإصدار ' + data.release.version + ' مثبت لديك أو أقدم من نسختك');
    el('appUpdateStage').hidden = !data.available;
    el('appUpdateDownload').hidden = !data.release.url;
  }
  async function refreshStatus() {
    const data = await call('status');
    const box = el('appUpdateProgress');
    box.hidden = data.state !== 'downloading';
    if (!box.hidden) {
      const percent = data.total ? Math.min(100, data.received / data.total * 100) : 0;
      box.querySelector('progress').value = percent;
      box.querySelector('span').textContent = Math.round(percent) + '%';
    }
    if (data.state === 'ready') message('الإصدار ' + data.version + ' جاهز للتثبيت');
    if (data.state === 'error') message(data.error);
    const list = el('appUpdateHistory'); list.replaceChildren();
    for (const item of data.history || []) {
      const row = document.createElement('div'); row.className = 'update-history-row';
      const label = document.createElement('span'); label.textContent = 'الإصدار ' + item.version + (item.older ? ' — نسخة سابقة محفوظة' : ' — مُثبّت محفوظ');
      const button = document.createElement('button'); button.className = 'btn ghost'; button.textContent = item.older ? 'فتح مُثبّت النسخة السابقة' : 'فتح المُثبّت';
      button.onclick = () => attempt(async () => {
        if (!confirm('رح يفتح مُثبّت الإصدار ' + item.version + '. احفظ شغلك وأوقف التحميلات قبل المتابعة.')) return;
        message((await call('install', {id: item.id, confirmed: true})).message);
      });
      row.append(label, button); list.appendChild(row);
    }
    return data.state === 'downloading';
  }
  async function poll() {
    if (polling) return;
    polling = true;
    try {
      while (await refreshStatus()) await new Promise(resolve => setTimeout(resolve, 900));
    } finally { polling = false; }
  }
  async function attempt(action) {
    try { await action(); } catch (error) { message(error.message || 'تعذّر تنفيذ الطلب'); }
  }
  el('appUpdateSave').onclick = () => attempt(async () => { await call('config', {url: el('appUpdateSource').value.trim()}); message('تم حفظ مصدر التحديثات'); });
  el('appUpdateCheck').onclick = () => attempt(async () => {
    el('appUpdateCheck').disabled = true; message('جاري فحص الإصدار…');
    try { await call('config', {url: el('appUpdateSource').value.trim()}); showRelease(await call('check')); }
    finally { el('appUpdateCheck').disabled = false; }
  });
  el('appUpdateImport').onclick = () => el('appUpdateManifest').click();
  el('appUpdateManifest').onchange = event => attempt(async () => {
    const file = event.target.files[0]; if (!file) return;
    if (file.size > 65536) throw new Error('ملف الإصدار أكبر من الحد المسموح');
    const manifest = JSON.parse(await file.text()); showRelease(await call('import', {manifest})); event.target.value = '';
  });
  el('appUpdateDownload').onclick = () => attempt(async () => { await call('download'); await poll(); });
  el('appUpdateLocal').onclick = () => attempt(async () => { const data = await call('local'); if (!data.cancelled) await poll(); });
  attempt(async () => { const data = await call('config'); el('appUpdateSource').value = data.url; message('الإصدار الحالي: ' + data.version + (data.configured ? '' : ' — مصدر التحديثات غير مضبوط')); await refreshStatus(); });
})();
