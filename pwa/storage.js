'use strict';
// Keep the v1.2.0 database and ledger key. Snapshots and reminder dates never
// enter the portable JSON file or the service worker cache.
const storage = (() => {
  const name = 'yueji:' + new URL('./', location.href).pathname;
  const stale = '账本已在其他窗口更改或被清除。请刷新后重试';
  let snapshot, state, writeError;
  const dayNumber = date => Date.parse(date + 'T00:00:00Z') / 86400000;

  function transaction(mode, run) {
    return new Promise((resolve, reject) => {
      const request = indexedDB.open(name, 1);
      request.onupgradeneeded = () => request.result.createObjectStore('books');
      request.onerror = () => reject(request.error);
      request.onsuccess = () => {
        const db = request.result;
        const tx = db.transaction('books', mode);
        db.close();
        let result;
        tx.onabort = () => reject(tx.error || Error(stale));
        tx.oncomplete = () => resolve(result);
        run(tx.objectStore('books'), value => { result = value; });
      };
    });
  }

  // Compare and write in one transaction, including the reminder confirmation.
  async function change(operation, next, keepHistory = true) {
    const today = Book.today();
    const result = await transaction('readwrite', (store, finish) => {
      const current = store.get('ledger');
      const meta = store.get('backupState');
      meta.onsuccess = () => {
        const raw = current.result;
        if (operation !== 'load' && snapshot !== raw) {
          writeError = stale;
          return store.transaction.abort();
        }
        const info = {days:[], ...meta.result};
        const recent = date => dayNumber(today) - dayNumber(date) < 7 && date <= today;
        for (const date of info.days) {
          if (!recent(date)) store.delete('day:' + date);
        }
        info.days = info.days.filter(recent);
        if (info.previous && !recent(info.previous)) {
          store.delete('previous');
          delete info.previous;
        }
        if (operation === 'save') {
          if (keepHistory && raw !== next) {
            if (!info.days.includes(today)) {
              store.put(raw || next, 'day:' + today);
              info.days.unshift(today);
            }
            if (raw) {
              store.put(raw, 'previous');
              info.previous = today;
            }
          }
          info.skipped = !keepHistory;
          store.put(next, 'ledger');
        }
        if (operation === 'confirm') info.confirmed = today;
        if (!info.since && (raw || next)) info.since = today;
        if ((raw || next || meta.result) && JSON.stringify(info) !== JSON.stringify(meta.result)) {
          store.put(info, 'backupState');
        }
        finish({raw:operation === 'save' ? next : raw, info});
      };
    });
    snapshot = result.raw;
    state = result.info;
    return snapshot;
  }

  async function write(raw) {
    writeError = '未保存，请检查剩余空间和网站存储权限';
    if (new Blob([raw]).size > 8 * 1024 * 1024) {
      writeError = '未保存，账本不能超过 8 MiB';
      return false;
    }
    document.body.inert = true;
    try {
      try { await change('save',raw); }
      catch (err) {
        if (err.name !== 'QuotaExceededError') throw err;
        await change('save',raw,false);
      }
      return true;
    } finally {
      document.body.inert = false;
    }
  }
  function history(key) {
    return transaction('readonly', (store, finish) => {
      const item = store.get(key);
      item.onsuccess = () => finish(item.result);
    });
  }
  return {
    read: () => change('load'), write, history,
    confirm: () => change('confirm'),
    get writeError() { return writeError; },
    get info() { return state; },
    get overdue() {
      const start = state.confirmed || state.since;
      return start && dayNumber(Book.today()) - dayNumber(start) >= 7;
    }
  };
})();
