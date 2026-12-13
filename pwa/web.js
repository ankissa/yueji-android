'use strict';
window.Ledger = (() => {
  const maxBytes = 8 * 1024 * 1024;
  const ios = /iPhone|iPad|iPod/.test(navigator.userAgent) ||
    (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const standalone = navigator.standalone || matchMedia('(display-mode: standalone)').matches;
  const banner = document.getElementById('install');
  banner.hidden = !ios || standalone;
  document.getElementById('dismiss').onclick = () => { banner.hidden = true; };

  // Compare the last snapshot within the same transaction as the write.
  // A stale Safari tab must never silently overwrite a newer book.
  let snapshot, writeError;
  function access(next) {
    const saving = next !== undefined;
    return new Promise((resolve, reject) => {
      const request = indexedDB.open('yueji:' + new URL('./', location.href).pathname, 1);
      request.onupgradeneeded = () => request.result.createObjectStore('books');
      request.onerror = () => reject(request.error);
      request.onsuccess = () => {
        const db = request.result;
        const tx = db.transaction('books', saving ? 'readwrite' : 'readonly');
        db.close();
        const store = tx.objectStore('books');
        const get = store.get('ledger');
        get.onsuccess = () => {
          if (!saving) return;
          if (snapshot !== get.result) {
            writeError = '账本已在其他窗口更改或被清除。未保存，请刷新后重试';
            tx.abort();
          } else store.put(next, 'ledger');
        };
        tx.onabort = () => reject(tx.error);
        tx.oncomplete = () => {
          snapshot = saving ? next : get.result;
          resolve(snapshot);
        };
      };
    });
  }
  async function write(raw) {
    writeError = '未保存，请检查剩余空间和网站存储权限';
    if (new Blob([raw]).size > maxBytes) {
      writeError = '未保存，账本不能超过 8 MiB';
      return false;
    }
    document.body.inert = true;
    try {
      await access(raw);
      return true;
    } finally {
      document.body.inert = false;
    }
  }

  const input = document.getElementById('importFile');
  input.onchange = async () => {
    const file = input.files[0];
    input.value = '';
    if (!file) return;
    if (file.size > maxBytes) return notify('备份超过 8 MiB，原账本未改动');
    try { restoreBook(await file.text()); }
    catch { notify('备份读取失败，原账本未改动'); }
  };

  async function backup(raw, csv) {
    const file = new File([raw], '月记-' + Book.today() + (csv ? '.csv' : '.json'),
      {type:csv ? 'text/csv' : 'application/json'});
    if (ios && navigator.canShare?.({files:[file]})) {
      try { await navigator.share({files:[file]}); return; }
      catch (error) { if (error.name === 'AbortError') return; }
    }
    const link = document.createElement('a');
    link.download = file.name;
    link.href = URL.createObjectURL(file);
    document.body.append(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(link.href), 60000);
  }

  let status = '正在准备离线文件…';
  function showStatus() {
    const target = document.getElementById('updates');
    if (!target) return;
    target.innerHTML = '<div class="row"><strong>网页版 · 试用</strong><span></span></div>' +
      '<small>联网打开时自动检查更新。关闭所有月记窗口后重新打开，即可使用已下载的新版。</small>' +
      '<small>账本仅存在当前浏览器或主屏幕应用中。无痕浏览、清理网站数据或存储不足可能导致丢失，请定期导出 JSON 备份。</small>' +
      (ios ? '<small>建议从主屏幕打开月记。导出时可选「存储到“文件”」。</small>' : '');
    target.querySelector('span').textContent = status;
  }
  function setStatus(text) {
    status = text;
    showStatus();
  }
  async function prepareOffline() {
    try {
      const reg = await navigator.serviceWorker.register('./sw.js', {updateViaCache:'none'});
      const observe = () => {
        const worker = reg.installing;
        if (worker) worker.addEventListener('statechange', () => {
          if (worker.state === 'installed' && reg.active) setStatus('新版已就绪，重开生效');
          if (worker.state === 'redundant' && !reg.active) setStatus('离线准备失败，请联网重试');
        });
      };
      reg.addEventListener('updatefound', observe);
      observe();
      await navigator.serviceWorker.ready;
      setStatus(reg.waiting ? '新版已就绪，重开生效' : '可离线使用');
    } catch {
      setStatus('离线未就绪，请联网重试');
    }
  }
  prepareOffline();
  return {
    read: () => access(), write, get writeError() { return writeError; },
    backup, restore: () => input.click(), version: () => '__VERSION__', showStatus
  };
})();
