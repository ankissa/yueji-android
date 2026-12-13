'use strict';
const fs = require('node:fs');
const path = require('node:path');
const {createHash} = require('node:crypto');
const android = path.resolve(__dirname, '../app/src/main');
const output = path.resolve(__dirname, '../out/pages');
const read = file => fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n');
const version = read(path.join(android, 'AndroidManifest.xml')).match(/android:versionName="([^"]+)"/)[1];
if (version !== '1.2.3') throw Error('Review the Android bridge before changing the PWA version');

// Keep APK sources untouched. Fail the build if the expected call sites change.
let app = read(path.join(android, 'assets/app.js'));
function adapt(before, after) {
  if (app.split(before).length !== 2) throw Error('Unexpected app.js hook: ' + before);
  app = app.replace(before, () => after);
}
adapt('function save(next', 'async function save(next');
adapt('if (!native.write(raw))', 'if (!await native.write(raw))');
adapt("notify('未保存，请检查剩余空间和账本大小')", "notify(native.writeError)");
adapt('function action(a,b)', 'async function action(a,b)');
adapt('const saved=save({...data,rows},', 'const saved=await save({...data,rows},');
adapt('try {\n  const raw=native.read();', '(async () => {\ntry {\n  const raw=await native.read();');
adapt('if(data)checkUpdate(false);', '})();');
adapt('function updateControls(){', 'function updateControls(){\n  if(native.showStatus) return native.showStatus();');
adapt('<section class="card"><h2>数据管理</h2>', '<section class="card" id="backups"><h2>账本备份</h2><div id="backupInfo"></div>');
adapt('备份全部账目和预算 · JSON', '备份到文件或快捷指令');
adapt('从 JSON 备份恢复', '从备份文件恢复');
adapt('数据仅保存在本机。卸载或清除应用数据前，请备份到应用外。导出的文件为明文，请妥善保管。',
  'JSON 含全部账目和预算，CSV 仅供查看。文件未加密，请妥善保管。');
adapt('请重新启动应用并检查设备存储。请勿卸载或清除数据。','请退出无痕浏览并检查网站存储权限和剩余空间。请勿清除网站数据。');
new Function(app); // Check syntax before publishing.

const files = new Map();
for (const file of ['index.html','manifest.webmanifest','web.css','storage.js','web.js','icon-180.png','icon-192.png','icon-512.png']) {
  const source = path.join(__dirname, file);
  files.set(file, file.endsWith('.png') ? fs.readFileSync(source) : read(source));
}
for (const file of ['model.js', 'style.css']) files.set(file, read(path.join(android, 'assets', file)));
files.set('app.js', app);
files.set('web.js', files.get('web.js').replace('__VERSION__', version));
const hash = createHash('sha256');
for (const [file, contents] of files) hash.update(file).update(contents);
const worker = read(path.join(__dirname, 'sw.js')).replace('__FILES__', JSON.stringify([...files.keys()]))
  .replace('__BUILD__', hash.digest('hex').slice(0, 20));
files.set('sw.js', worker);
fs.mkdirSync(output, {recursive:true});
for (const file of fs.readdirSync(output)) {
  if (!files.has(file)) throw Error('Unexpected file in output directory: ' + file);
}
for (const [file, contents] of files) fs.writeFileSync(path.join(output, file), contents);
console.log('Yueji PWA v' + version + ' · ' + files.size + ' files');
