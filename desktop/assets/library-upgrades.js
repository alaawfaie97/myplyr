/* Paged catalog browsing and explicitly previewed cleanup. Loaded after app UI. */
(() => {
  'use strict';
  const kinds = ['live', 'movies', 'series'];
  const PAGE_SIZE = 120;
  const RENDER_CHUNK = 24;
  const states = new Map();
  const names = new WeakMap();
  const collator = new Intl.Collator('ar', {numeric: true, sensitivity: 'base'});
  const number = value => Number(value || 0).toLocaleString('ar-SA');
  const frame = () => new Promise(resolve => requestAnimationFrame(resolve));
  const title = kind => kind[0].toUpperCase() + kind.slice(1);
  const catsId = kind => kind === 'movies' ? 'movieCats' : kind + 'Cats';

  function normalize(value) {
    return String(value || '').normalize('NFKD').toLowerCase()
      .replace(/[ؐ-ًؚ-ٰٟۖ-ۭـ]/g, '')
      .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ؤ/g, 'و').replace(/ئ/g, 'ي')
      .replace(/[٠-٩]/g, digit => String(digit.charCodeAt(0) - 0x660))
      .replace(/[۰-۹]/g, digit => String(digit.charCodeAt(0) - 0x6f0))
      .replace(/\s+/g, ' ').trim();
  }

  function searchName(item) {
    const old = names.get(item);
    if (old && old.raw === item.name) return old.value;
    const value = normalize(item.name);
    names.set(item, {raw: item.name, value});
    return value;
  }

  function status(state, message) {
    state.count.textContent = message;
  }

  function makeState(kind) {
    if (states.has(kind)) return states.get(kind);
    const grid = $(kind + 'Grid');
    if (!grid) return null;
    const bar = document.createElement('div');
    bar.className = 'library-tools';
    const count = document.createElement('span');
    count.className = 'library-count';
    count.setAttribute('role', 'status');
    count.setAttribute('aria-live', 'polite');
    const label = document.createElement('label');
    label.textContent = 'الترتيب ';
    const sort = document.createElement('select');
    sort.setAttribute('aria-label', 'ترتيب النتائج');
    [['source', 'ترتيب المصدر'], ['asc', 'الاسم: أ ← ي'], ['desc', 'الاسم: ي ← أ']].forEach(([value, text]) => {
      const option = document.createElement('option');
      option.value = value;
      option.textContent = text;
      sort.appendChild(option);
    });
    label.appendChild(sort);
    bar.append(count, label);
    grid.before(bar);
    const empty = document.createElement('div');
    empty.className = 'empty library-empty';
    empty.textContent = 'لا توجد نتائج مطابقة. جرّب كلمة أخرى أو اختر كل الأقسام.';
    empty.hidden = true;
    const more = document.createElement('button');
    more.type = 'button';
    more.className = 'btn ghost library-more';
    more.hidden = true;
    const position = document.createElement('span');
    position.className = 'library-position';
    const footer = document.createElement('div');
    footer.className = 'library-footer';
    footer.append(more, position);
    grid.after(empty, footer);
    const state = {kind, grid, count, sort, empty, more, position, matches: [], source: null,
      generation: 0, shown: 0, rendering: false, timer: null};
    states.set(kind, state);
    more.onclick = () => appendPage(state, state.generation);
    sort.onchange = () => renderCatalog(kind);
    const input = $('q' + title(kind));
    if (input) {
      input.removeAttribute('oninput');
      input.oninput = () => {
        // Cancel stale filtering/rendering immediately, including during debounce.
        state.generation += 1;
        clearTimeout(state.timer);
        state.more.hidden = true;
        state.timer = setTimeout(() => renderCatalog(kind), 140);
      };
    }
    return state;
  }

  function current(state, generation, source) {
    return state.generation === generation && DATA[state.kind] === source;
  }

  async function sortMatches(matches, descending, valid) {
    // Cooperative merge sort keeps large catalogs responsive while sorting.
    let source = matches;
    let target = new Array(matches.length);
    let work = 0;
    for (let width = 1; width < source.length; width *= 2) {
      for (let start = 0; start < source.length; start += 2 * width) {
        const middle = Math.min(start + width, source.length);
        const end = Math.min(start + 2 * width, source.length);
        let left = start;
        let right = middle;
        for (let out = start; out < end; out++) {
          const comparison = left < middle && right < end
            ? collator.compare(searchName(source[left]), searchName(source[right])) * (descending ? -1 : 1)
            : 0;
          target[out] = right >= end || (left < middle && comparison <= 0) ? source[left++] : source[right++];
          if (++work % 1500 === 0) {
            await frame();
            if (!valid()) return null;
          }
        }
      }
      [source, target] = [target, source];
    }
    return source;
  }

  async function renderCatalog(kind) {
    const state = makeState(kind);
    if (!state) return;
    clearTimeout(state.timer);
    const generation = ++state.generation;
    const source = DATA[kind] || [];
    const valid = () => current(state, generation, source);
    const query = normalize($('q' + title(kind))?.value).split(' ').filter(Boolean);
    const category = String(catSel[kind] || '');
    state.source = source;
    state.matches = [];
    state.shown = 0;
    state.rendering = false;
    state.grid.replaceChildren();
    state.grid.setAttribute('aria-busy', 'true');
    state.more.hidden = true;
    state.empty.hidden = true;
    state.position.textContent = '';
    status(state, 'جاري البحث في ' + number(source.length) + ' عنصر…');
    const matches = [];
    try {
      for (let start = 0; start < source.length; start += 700) {
        const end = Math.min(source.length, start + 700);
        for (let index = start; index < end; index++) {
          const item = source[index];
          if (!item || typeof item !== 'object') continue;
          if (category && String(item.cat) !== category) continue;
          if (query.length && !query.every(word => searchName(item).includes(word))) continue;
          matches.push(item);
        }
        if (end < source.length) {
          await frame();
          if (!valid()) return;
        }
      }
      let ordered = matches;
      if (state.sort.value !== 'source' && matches.length > 1) {
        status(state, 'جاري ترتيب ' + number(matches.length) + ' نتيجة…');
        ordered = await sortMatches(matches, state.sort.value === 'desc', valid);
        if (!ordered || !valid()) return;
      }
      if (!valid()) return;
      state.matches = ordered;
      status(state, number(ordered.length) + ' نتيجة من ' + number(source.length));
      state.empty.hidden = ordered.length > 0 || !source.length;
      await appendPage(state, generation);
    } catch (error) {
      if (valid()) {
        state.grid.setAttribute('aria-busy', 'false');
        status(state, 'تعذر عرض القائمة. أعد البحث.');
      }
    }
  }

  async function appendPage(state, generation) {
    if (state.rendering || state.generation !== generation) return;
    const valid = () => current(state, generation, state.source);
    state.rendering = true;
    state.more.disabled = true;
    const end = Math.min(state.matches.length, state.shown + PAGE_SIZE);
    try {
      while (state.shown < end) {
        if (!valid()) return;
        const fragment = document.createDocumentFragment();
        const batchEnd = Math.min(end, state.shown + RENDER_CHUNK);
        while (state.shown < batchEnd) {
          fragment.appendChild(card(state.matches[state.shown++], state.kind));
        }
        state.grid.appendChild(fragment);
        if (state.shown < end) await frame();
      }
      if (!valid()) return;
      state.position.textContent = 'المعروض ' + number(state.shown) + ' من ' + number(state.matches.length);
      state.more.textContent = 'عرض المزيد (' + number(Math.min(PAGE_SIZE, state.matches.length - state.shown)) + ')';
      state.more.hidden = state.shown >= state.matches.length;
    } finally {
      if (valid()) {
        state.rendering = false;
        state.more.disabled = false;
        state.grid.setAttribute('aria-busy', 'false');
      }
    }
  }

  // Existing inline handlers and async ensureData calls resolve these globals.
  renderLive = () => renderCatalog('live');
  renderMovies = () => renderCatalog('movies');
  renderSeries = () => renderCatalog('series');
  renderCats = kind => {
    const element = $(catsId(kind));
    if (!element) return;
    element.replaceChildren();
    const categories = [{id: '', name: 'الكل'}, ...(CATS[kind] || [])];
    for (const category of categories) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'btn ghost';
      button.textContent = category.name;
      button.style.padding = '6px 14px';
      const selected = String(category.id) === String(catSel[kind] || '');
      button.style.borderColor = selected ? 'var(--accent)' : '';
      button.setAttribute('aria-pressed', String(selected));
      button.onclick = () => {
        catSel[kind] = category.id;
        for (const child of element.children) {
          const chosen = child === button;
          child.style.borderColor = chosen ? 'var(--accent)' : '';
          child.setAttribute('aria-pressed', String(chosen));
        }
        renderCatalog(kind);
      };
      element.appendChild(button);
    }
  };
  function clearCatalogViews() {
    for (const state of states.values()) {
      state.generation += 1;
      clearTimeout(state.timer);
      state.matches = [];
      state.source = null;
      state.shown = 0;
      state.rendering = false;
      state.grid.replaceChildren();
      state.grid.setAttribute('aria-busy', 'false');
      state.more.hidden = true;
      state.empty.hidden = true;
      state.position.textContent = '';
      status(state, '');
    }
    kinds.forEach(kind => $(catsId(kind))?.replaceChildren());
  }
  const originalReset = resetIptvData;
  resetIptvData = () => {
    clearCatalogViews();
    originalReset();
  };
  kinds.forEach(makeState);
  window.addEventListener('myplyr:backup-restored', () => {
    // This event must stay local: other reset wrappers can fetch provider data.
    DATA = {live: [], movies: [], series: []};
    CATS = {live: [], movies: [], series: []};
    catSel = {live: '', movies: '', series: ''};
    clearCatalogViews();
  });

  const sizeText = value => Number(value || 0) >= 1073741824
    ? (value / 1073741824).toFixed(2) + ' GB' : (Number(value || 0) / 1048576).toFixed(1) + ' MB';
  let cleanupBusy = false;

  function cleanupConfirmation(preview) {
    return new Promise(resolve => {
      const previousFocus = document.activeElement;
      const overlay = document.createElement('div');
      overlay.className = 'library-cleanup-overlay';
      const dialog = document.createElement('div');
      dialog.className = 'library-cleanup-dialog';
      dialog.setAttribute('role', 'dialog');
      dialog.setAttribute('aria-modal', 'true');
      dialog.setAttribute('aria-labelledby', 'libraryCleanupTitle');
      const heading = document.createElement('h3');
      heading.id = 'libraryCleanupTitle';
      heading.textContent = 'معاينة التنظيف';
      const summary = document.createElement('p');
      summary.textContent = number(preview.count) + ' ملف — ' + sizeText(preview.bytes);
      const hint = document.createElement('p');
      hint.className = 'library-cleanup-hint';
      hint.textContent = 'تُنقل الملفات إلى سلة المحذوفات أو مجلد عزل قابل للاسترجاع. تبقى ملفات التحميل الجاري والمتوقف القابل للاستكمال محمية. لا تتحرر المساحة حتى إفراغ السلة أو إزالة ملفات العزل يدوياً.';
      const protectedInfo = document.createElement('p');
      protectedInfo.className = 'library-cleanup-hint';
      protectedInfo.textContent = 'ملفات محمية: ' + number(preview.protected_count) + ' · تعذر فحص: ' + number(preview.skipped_count);
      const files = document.createElement('ul');
      files.className = 'library-cleanup-files';
      const showMore = document.createElement('button');
      showMore.type = 'button';
      showMore.className = 'btn ghost';
      let displayed = 0;
      const addFiles = () => {
        const end = Math.min(displayed + 100, preview.files.length);
        const fragment = document.createDocumentFragment();
        for (; displayed < end; displayed++) {
          const item = preview.files[displayed];
          const row = document.createElement('li');
          const name = document.createElement('span');
          name.textContent = item.name;
          name.dir = 'auto';
          const detail = document.createElement('small');
          detail.textContent = sizeText(item.size) + (item.keep ? ' · ستبقى: ' + item.keep : '');
          row.append(name, detail);
          fragment.appendChild(row);
        }
        files.appendChild(fragment);
        showMore.textContent = 'عرض أسماء إضافية (' + number(preview.files.length - displayed) + ')';
        showMore.hidden = displayed >= preview.files.length;
      };
      showMore.onclick = addFiles;
      addFiles();
      const actions = document.createElement('div');
      actions.className = 'library-cleanup-actions';
      const cancel = document.createElement('button');
      cancel.type = 'button';
      cancel.className = 'btn ghost';
      cancel.textContent = 'إلغاء';
      const apply = document.createElement('button');
      apply.type = 'button';
      apply.className = 'btn';
      apply.textContent = 'تأكيد نقل ' + number(preview.count) + ' ملف';
      let finished = false;
      const close = accepted => {
        if (finished) return;
        finished = true;
        document.removeEventListener('keydown', keyboard, true);
        overlay.remove();
        if (previousFocus && previousFocus.isConnected) previousFocus.focus();
        resolve(accepted);
      };
      const keyboard = event => {
        if (event.key === 'Escape') {
          event.preventDefault();
          event.stopPropagation();
          close(false);
        } else if (event.key === 'Tab') {
          const controls = [...dialog.querySelectorAll('button')].filter(button => !button.hidden && !button.disabled);
          const first = controls[0];
          const last = controls[controls.length - 1];
          if (event.shiftKey && document.activeElement === first) {event.preventDefault(); last.focus();}
          if (!event.shiftKey && document.activeElement === last) {event.preventDefault(); first.focus();}
        }
      };
      cancel.onclick = () => close(false);
      apply.onclick = () => close(true);
      overlay.onclick = event => {if (event.target === overlay) close(false);};
      actions.append(cancel, apply);
      dialog.append(heading, summary, hint, protectedInfo, files, showMore, actions);
      overlay.appendChild(dialog);
      document.body.appendChild(overlay);
      document.addEventListener('keydown', keyboard, true);
      cancel.focus();
    });
  }

  cleanDownloads = async mode => {
    if (cleanupBusy) return toast('فحص التنظيف جارٍ؛ انتظر اكتماله.');
    if (!['incomplete', 'dupes'].includes(mode)) return;
    cleanupBusy = true;
    const buttons = [...document.querySelectorAll('#tab-downloads button[onclick*="cleanDownloads"]')];
    buttons.forEach(button => button.disabled = true);
    try {
      toast('جاري الفحص الآمن؛ قد يستغرق التحقق من الملفات الكبيرة وقتاً…');
      const preview = await api('/api/clean_downloads', {action: 'preview', mode});
      if (!preview.ok) throw new Error(preview.error || 'تعذر فحص التنزيلات');
      if (!preview.count) {
        toast('لا توجد ملفات قابلة للتنظيف. ملفات التحميل القابل للاستكمال محمية.');
        return;
      }
      if (!await cleanupConfirmation(preview)) return;
      toast('جاري إعادة التحقق ونقل الملفات…');
      const result = await api('/api/clean_downloads', {action: 'apply', token: preview.token});
      if (!result.ok) throw new Error(result.error || 'انتهت المعاينة؛ أعد الفحص');
      let message = 'تم نقل ' + number(result.count) + ' ملف (' + sizeText(result.bytes) + ')';
      if (result.quarantined) message += ' · العزل: ' + number(result.quarantined);
      if (result.skipped_count) message += ' · تم تجاوز ' + number(result.skipped_count) + ' ملف تغيّر أو أصبح محمياً';
      toast(message);
      if (result.quarantine_dir) {
        const info = document.createElement('p');
        info.className = 'library-quarantine-note';
        info.dir = 'auto';
        info.textContent = 'الاسترجاع: افتح مجلد التنزيلات ثم .myplyr-quarantine وأعد الملف إلى مكانه إذا لم يوجد ملف بنفس الاسم. آخر عزل: ' + result.quarantine_dir;
        const old = $('libraryQuarantineNote');
        if (old) old.remove();
        info.id = 'libraryQuarantineNote';
        $('dlRows').before(info);
      }
      await pollDl();
    } catch (error) {
      toast('تعذر التنظيف: ' + (error.message || 'أعد المحاولة'));
    } finally {
      cleanupBusy = false;
      buttons.forEach(button => button.disabled = false);
    }
  };
})();
