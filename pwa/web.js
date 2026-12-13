'use strict';
window.Ledger = (() => {
  const maxBytes = 8 * 1024 * 1024;
  const ios = /iPhone|iPad|iPod/.test(navigator.userAgent) ||
    (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const standalone = navigator.standalone || matchMedia('(display-mode: standalone)').matches;
  const banner = document.getElementById('install');
  banner.hidden = !ios || standalone;
  document.getElementById('dismiss').onclick = () => { banner.hidden = true; };

  const input = document.getElementById('importFile');
  input.onchange = async () => {
    const file = input.files[0];
    input.value = '';
    if (!file) return;
    if (file.size > maxBytes) return notify('备份超过 8 MiB，原账本未改动');
    try { restoreBook(await file.text()); }
    catch { notify('备份读取失败，原账本未改动'); }
  };

  const webButton = (key, label, style = 'link') =>
    '<button type="button" data-web="' + key + '" class="' + style + '">' + label + '</button>';

  function download(file) {
    const link = document.createElement('a');
    link.download = file.name;
    link.href = URL.createObjectURL(file);
    document.body.append(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(link.href), 60000);
  }

  function showGuide() {
    openSheet('设置「月记备份」', `
      <ol class="steps">
        <li>在「文件」中打开 iCloud 云盘，新建「月记」文件夹。</li>
        <li>打开「快捷指令」，点 ＋，将新指令命名为「月记备份」。</li>
        <li>在「详细信息」开启「在共享表单中显示」。接收类型选「文件」，找不到时可先选「任何内容」。</li>
        <li>添加「存储文件」，输入选「快捷指令输入」。展开选项，关闭「询问存储位置」，点文件夹选择 iCloud 云盘里的「月记」。关闭覆盖同名文件，保存指令。</li>
        <li>返回月记，点「备份到文件或快捷指令」，在分享面板选「月记备份」。首次运行时允许访问指定文件夹。</li>
      </ol>
      <p>未看到指令时，可先「存储到文件」，再到「文件」中长按备份分享。请检查文件名和大小，云端同步进度以「文件」为准。</p>
      ${btn('close','知道了','primary')}`);
  }

  function checkFile(file, shared) {
    const hint = shared ? '在「文件」中检查所选位置。使用快捷指令时，请打开 iCloud 云盘里的「月记」。' :
      '已请求下载。请先在下载目录找到文件。如需存入 iCloud，可长按文件分享给「月记备份」。';
    openSheet('检查备份文件', `<p>${hint}</p>
      <div class="hint backupName">${esc(file.name)} · ${Math.ceil(file.size / 1024)} KB</div>
      <p>月记无法核实文件是否保存或同步。确认后，7 天内不再提醒备份。</p>
      ${webButton('confirmFile','我已看到备份文件','primary')}
      ${btn('close','暂不确认','link')}`);
  }

  async function backup(raw, csv, downloadOnly = false) {
    const now = new Date();
    const stamp = Book.today(now) + '_' + [now.getHours(),now.getMinutes(),now.getSeconds()]
      .map(n=>String(n).padStart(2,'0')).join('');
    const name = '月记_' + stamp;
    const file = new File([raw], name + (csv ? '.csv' : '.json'),
      {type:csv ? 'text/csv' : 'application/json'});
    if (ios && !downloadOnly && navigator.share && navigator.canShare) {
      // Some iOS versions only accept plain text files in the share sheet.
      // Keep the exact JSON bytes so the same restore validator can read either.
      const candidates = [file];
      if (!csv) candidates.push(new File([file], name + '.txt', {type:'text/plain'}));
      for (const item of candidates) {
        try {
          if (!navigator.canShare({files:[item]})) continue;
          await navigator.share({files:[item]});
        } catch (error) {
          if (error.name === 'AbortError') return;
          break;
        }
        if (!csv) checkFile(item, true);
        return;
      }
    }
    download(file);
    if (!csv) checkFile(file, false);
  }

  function showHistory() {
    const {days, previous} = storage.info;
    const rows = [];
    if (previous) rows.push(webButton('previous','上一次修改前 · ' + esc(previous),'past'));
    for (const date of days) rows.push(webButton('day:' + date,esc(date) + ' · 当日快照','past'));
    openSheet('本地快照', `<p>最近 7 天，每天首次改账前留一份。新账本首次保存时留存第一笔。另保留上一次修改前的账本。</p>
      ${rows.join('') || '<div class="hint">首次保存账目或预算后会自动生成快照。</div>'}
      <p>点选后可预览笔数并确认恢复。快照与账本存在同一设备，清除网站数据会一并删除。</p>`);
  }

  document.addEventListener('click', async event => {
    const key = event.target.closest('[data-web]')?.dataset.web;
    if (!key) return;
    if (key === 'guide') return showGuide();
    if (key === 'history') return showHistory();
    if (key === 'download') return backup(JSON.stringify(data), false, true);
    if (key === 'confirmFile') {
      try { await storage.confirm(); }
      catch { return notify('确认未记录，请刷新后检查账本和存储空间'); }
      closeSheet();
      showStatus();
      return notify('已记录你的备份确认');
    }
    if (key === 'previous' || key.startsWith('day:')) {
      try {
        const raw = await storage.history(key);
        if (!raw) return notify('快照已过期，请刷新');
        closeSheet();
        restoreBook(raw);
      } catch { notify('快照读取失败，账本未改动'); }
    }
  });

  function showBackupInfo() {
    if (!storage.info || !data) return;
    const {confirmed, skipped} = storage.info;
    const notice = document.getElementById('updateNotice');
    const due = storage.overdue && (data.rows.length || Object.keys(data.budgets).length);
    if (notice) {
      notice.hidden = !due && !skipped;
      notice.innerHTML = '<b>' + (skipped ? '空间不足，最近一次未留快照' : '已有 7 天未确认备份') +
        '</b>' + btn('backup','去备份','pill');
    }
    const box = document.getElementById('backupInfo');
    if (box) {
      box.innerHTML = '<small>' + (confirmed ? '上次手动确认 · ' + esc(confirmed) : '尚未确认备份 · 每 7 天提醒') + '</small>' +
        (ios ? webButton('guide','设置 iCloud 快捷指令') : '') +
        (skipped ? '<p class="red">空间不足，最近一次修改未留快照。</p>' : '');
      if (!document.getElementById('backupTools')) {
        const tools = document.createElement('div');
        tools.id = 'backupTools';
        tools.innerHTML = webButton('history','本地快照 · 7 天','pill') +
          (ios ? webButton('download','直接下载 JSON','pill') : '');
        document.getElementById('backups').append(tools);
      }
    }
  }

  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) showBackupInfo();
  });

  let status = '正在准备离线文件…';
  function showStatus() {
    showBackupInfo();
    const target = document.getElementById('updates');
    if (!target) return;
    target.innerHTML = '<div class="row"><strong>网页版 · 试用</strong><span></span></div>' +
      '<small>联网检查更新，关闭所有月记窗口再打开即可更新。</small>' +
      '<small>请固定从同一入口打开。无痕浏览、清理网站数据或空间不足可能导致账本和快照丢失。</small>';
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
  const durations = {key:8, select:12, confirm:20};
  return {
    theme: () => localStorage.getItem('yueji.theme'),
    setTheme: mode => localStorage.setItem('yueji.theme', mode),
    haptic: typeof navigator.vibrate === 'function' ? type => navigator.vibrate(durations[type]) : null,
    hapticsEnabled: () => localStorage.getItem('yueji.haptics') !== 'off',
    setHapticsEnabled: enabled => localStorage.setItem('yueji.haptics', enabled ? 'on' : 'off'),
    read: storage.read, write: storage.write, get writeError() { return storage.writeError; },
    backup, restore: () => input.click(), version: () => '__VERSION__', showStatus
  };
})();
