// Hàng rào kiểm tra tĩnh nhẹ cho toàn bộ kho mã nguồn (không thêm phụ thuộc ngoài):
// 1. Cấm parent-ui/src gọi trực tiếp crypto.randomUUID() (trên HTTP mạng LAN không an toàn sẽ gây màn hình trắng);
// 2. Cấm các thành phần nghiệp vụ trong parent-ui/src hardcode mã màu hex (phải dùng Token trong theme.css, trừ danh sách ngoại lệ);
// 3. Kiểm tra các script không phải vendor trong app/web/assets/js/ tuân thủ nghiêm ngặt ES5 (tương thích WebView TV Android 5/6 cũ);
// 4. Kiểm tra Manifest của :parent tuân thủ nguyên tắc 0 quyền nhạy cảm (chỉ INTERNET + ACCESS_NETWORK_STATE);
// 5. Giới hạn số dòng code thuần mỗi tệp (.ts <= 300, .tsx <= 400, .kt <= 450, app/web .js <= 400);
// 6. Cấm tạo mới tên tệp mơ hồ (utils / helpers / common / misc, chỉ giữ ngoại lệ lib/utils.ts chuẩn shadcn).
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { basename, join, relative, resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parse as parseJs } from 'acorn';

const parentUiDir = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(parentUiDir, '..');
const failures = [];

function walk(dir, filterFn, acc = []) {
  if (!existsSync(dir)) return acc;
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = join(dir, entry.name);
    if (entry.isDirectory()) {
      walk(full, filterFn, acc);
    } else if (filterFn(full, entry.name)) {
      acc.push(full);
    }
  }
  return acc;
}

function stripJsComments(source) {
  let out = '';
  let i = 0;
  let inSingle = false;
  let inDouble = false;
  let inTemplate = false;
  let inLineComment = false;
  let inBlockComment = false;
  while (i < source.length) {
    const ch = source[i];
    const next = source[i + 1];
    if (inLineComment) {
      if (ch === '\n') { inLineComment = false; out += '\n'; }
      i++; continue;
    }
    if (inBlockComment) {
      if (ch === '*' && next === '/') { inBlockComment = false; i += 2; continue; }
      if (ch === '\n') out += '\n';
      i++; continue;
    }
    if (inSingle) {
      out += ch;
      if (ch === '\\' && i + 1 < source.length) { out += next; i += 2; continue; }
      if (ch === "'") inSingle = false;
      i++; continue;
    }
    if (inDouble) {
      out += ch;
      if (ch === '\\' && i + 1 < source.length) { out += next; i += 2; continue; }
      if (ch === '"') inDouble = false;
      i++; continue;
    }
    if (inTemplate) {
      out += ch;
      if (ch === '\\' && i + 1 < source.length) { out += next; i += 2; continue; }
      if (ch === '`') inTemplate = false;
      i++; continue;
    }
    if (ch === '/' && next === '/') { inLineComment = true; i += 2; continue; }
    if (ch === '/' && next === '*') { inBlockComment = true; i += 2; continue; }
    if (ch === "'") inSingle = true;
    else if (ch === '"') inDouble = true;
    else if (ch === '`') inTemplate = true;
    out += ch;
    i++;
  }
  return out;
}

function countCodeLines(source) {
  let code = 0;
  for (const line of source.split(/\r?\n/)) {
    const t = line.trim();
    if (!t || t.startsWith('//') || t.startsWith('*') || t.startsWith('/*')) continue;
    code++;
  }
  return code;
}

const VAGUE_NAME_RE = /(?:^|[-_.])(?:utils?|helpers?|common|misc)\.[a-z0-9]+$/i;
const VAGUE_NAME_ALLOWLIST = new Set([
  'parent-ui/src/lib/utils.ts', // Tiện ích cn() chuẩn của shadcn/ui
]);

const MAX_LINES_ALLOWLIST = new Set([
  'parent-ui/src/components/ui/sidebar.tsx', // Thành phần sidebar gốc của shadcn/ui
]);

function checkNameAndLines(rel, source, maxLines) {
  if (!VAGUE_NAME_ALLOWLIST.has(rel) && VAGUE_NAME_RE.test(basename(rel))) {
    failures.push(`[no-vague-name] ${rel} cấm đặt tên mơ hồ utils/helpers/common/misc, hãy đặt theo khái niệm nghiệp vụ`);
  }
  if (!MAX_LINES_ALLOWLIST.has(rel)) {
    const codeLines = countCodeLines(source);
    if (codeLines > maxLines) {
      failures.push(`[max-lines] ${rel} có ${codeLines} dòng code thuần, vượt giới hạn ${maxLines}, hãy tách mô-đun theo trách nhiệm`);
    }
  }
}

// 1, 2, 5, 6. Kiểm tra TS/TSX trong parent-ui/src
const HEX_ALLOWLIST = new Set([
  'parent-ui/src/components/bank/question-image.ts', // Xuất ảnh JPEG từ Canvas cần tô nền trắng
  'parent-ui/src/FeedbackPanel.tsx',                 // Ô màu xem trước giao diện sáng/tối trên TV
  'parent-ui/src/main.tsx',                          // Thẻ <meta name="theme-color"> của trình duyệt
]);
const HEX_STRING_RE = /['"`][^'"`\n]*#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})\b[^'"`\n]*['"`]/;

const uiFiles = walk(
  join(parentUiDir, 'src'),
  (_, name) => /\.(ts|tsx)$/.test(name) && !name.endsWith('.test.ts') && !name.endsWith('.test.tsx')
);

for (const file of uiFiles) {
  const rel = relative(repoRoot, file).replace(/\\/g, '/');
  const raw = readFileSync(file, 'utf8');
  checkNameAndLines(rel, raw, rel.endsWith('.tsx') ? 400 : 300);

  const clean = stripJsComments(raw);
  const lines = clean.split('\n');
  lines.forEach((line, idx) => {
    if (/\brandomUUID\s*\(/.test(line)) {
      failures.push(`[no-random-uuid] ${rel}:${idx + 1} cấm gọi randomUUID() trong giao diện HTTP mạng LAN, ngữ cảnh không an toàn sẽ gây trắng trang`);
    }
    if (!HEX_ALLOWLIST.has(rel) && HEX_STRING_RE.test(line)) {
      failures.push(`[no-hardcoded-hex] ${rel}:${idx + 1} cấm viết trực tiếp mã màu hex, hãy dùng Token trong parent-ui/src/theme.css hoặc color-mix()`);
    }
  });
}

// 3, 5, 6. Kiểm tra app/web/assets/js/ tuân thủ ES5 và giới hạn dòng (trừ *.min.js bên thứ ba)
const webJsDir = join(repoRoot, 'app/web/assets/js');
const webJsFiles = walk(webJsDir, (_, name) => name.endsWith('.js') && !name.endsWith('.min.js'));
for (const file of webJsFiles) {
  const rel = relative(repoRoot, file).replace(/\\/g, '/');
  const code = readFileSync(file, 'utf8');
  checkNameAndLines(rel, code, 400);
  try {
    parseJs(code, { ecmaVersion: 5, sourceType: 'script' });
  } catch (err) {
    const loc = err?.loc ? `${err.loc.line}:${err.loc.column}` : '?';
    failures.push(`[app-web-es5] ${rel}:${loc} xuất hiện cú pháp không phải ES5 (WebView TV cũ sẽ trắng trang): ${err.message}`);
  }
}

// 4. Kiểm tra ranh giới 0 quyền nhạy cảm của ứng dụng phụ huynh :parent
const parentManifest = join(repoRoot, 'app/native/parent/src/main/AndroidManifest.xml');
if (existsSync(parentManifest)) {
  const xml = readFileSync(parentManifest, 'utf8');
  const allowed = new Set(['android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE']);
  for (const m of xml.matchAll(/<uses-permission\b[^>]*android:name="([^"]+)"/g)) {
    const perm = m[1];
    if (!allowed.has(perm)) {
      failures.push(`[parent-minimal-perms] app/native/parent/src/main/AndroidManifest.xml cấm khai báo quyền nhạy cảm: ${perm}`);
    }
  }
}

// 5 & 6. Kiểm tra số dòng và tên tệp nguồn Kotlin Android
const ktFiles = [
  ...walk(join(repoRoot, 'app/native/app/src/main/java'), (_, name) => name.endsWith('.kt')),
  ...walk(join(repoRoot, 'app/native/parent/src/main/java'), (_, name) => name.endsWith('.kt')),
];
for (const file of ktFiles) {
  const rel = relative(repoRoot, file).replace(/\\/g, '/');
  const raw = readFileSync(file, 'utf8');
  checkNameAndLines(rel, raw, 450);
}

if (failures.length > 0) {
  console.error('Kiểm tra repo-guard không đạt:');
  for (const msg of failures) console.error('  ✗', msg);
  process.exit(1);
}

console.log(`PASS repo-guard (${uiFiles.length} UI, ${webJsFiles.length} ES5, ${ktFiles.length} Kotlin, parent perms)`);
