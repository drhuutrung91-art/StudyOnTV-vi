// Công cụ ánh xạ trường ngân hàng câu hỏi ngoài, làm sạch văn bản, trích xuất lựa chọn và phân tích đáp án.

// Bí danh dạng câu hỏi. Key đã loại bỏ khoảng trắng, gạch dưới, gạch nối và chuyển sang chữ thường.
export const QUESTION_TYPES: Record<string, string> = {
  single: 'single', singlechoice: 'single', radio: 'single', onechoice: 'single',
  'trắcnghiệm1đápán': 'single', 'chọn1đápán': 'single', 'trắcnghiệm': 'single', 'mộtđápán': 'single', 'chọn1': 'single',
  multiple: 'multiple', multichoice: 'multiple', multiplechoice: 'multiple', checkbox: 'multiple', multianswer: 'multiple',
  'nhiềuđápán': 'multiple', 'chọnnhiều': 'multiple', 'trắcnghiệmnhiềuđápán': 'multiple', 'chọnnhiềuđápán': 'multiple',
  boolean: 'boolean', judge: 'boolean', judgement: 'boolean', truefalse: 'boolean', tf: 'boolean',
  'đúngsai': 'boolean', 'đúng/sai': 'boolean', 'phánđoán': 'boolean',
  text: 'text', fill: 'text', blank: 'text', fillblank: 'text', fillintheblank: 'text', short: 'text',
  'điềnkhuyết': 'text', 'điềntừ': 'text', 'điềnvàochỗtrống': 'text', 'điềnđápán': 'text',
  subjective: 'subjective', essay: 'subjective', shortanswer: 'subjective', qa: 'subjective', open: 'subjective',
  'tựluận': 'subjective', 'hỏiđáp': 'subjective', 'trảlờingắn': 'subjective', 'câuhỏimở': 'subjective',
};

export const STEM_KEYS = ['q', 'stem', 'question', 'questionText', 'title', 'content', 'text', 'đề bài', 'câu hỏi', 'nội dung', 'câu'];
export const OPTION_KEYS = ['a', 'options', 'choices', 'opts', 'option', 'items', 'lựa chọn', 'đáp án lựa chọn', 'phương án', 'các lựa chọn'];
export const TIP_KEYS = ['tip', 'explanation', 'explain', 'analysis', 'answerAnalysis', 'giải thích', 'lời giải', 'hướng dẫn', 'gợi ý'];
export const SUBJECT_KEYS = ['subject', 'môn học', 'môn'];
export const LEVEL_KEYS = ['level', 'grade', 'lớp', 'cấp học', 'trình độ'];
export const BANK_KEYS = ['bank', 'bankName', 'ngân hàng', 'tên ngân hàng', 'bộ đề'];
export const IMAGE_KEYS = ['image', 'imageUrl', 'img', 'hình ảnh', 'ảnh'];
export const IMAGES_KEYS = ['images', 'imageUrls', 'imgs', 'danh sách ảnh', 'ảnh minh họa'];
export const OPTION_IMAGES_KEYS = ['optionImages', 'option_images', 'ảnh lựa chọn'];
export const AUDIO_KEYS = ['audio', 'audioUrl', 'âm thanh'];
// Văn bản nghe: chỉ chuyển cho đọc to, không hiện trên màn hình (chọn 1 trong 2 với audio)
export const LISTEN_KEYS = ['listen', 'listenText', 'listening', 'bài nghe', 'văn bản nghe', 'nội dung nghe'];
export const LANGUAGE_KEYS = ['language', 'lang', 'ngôn ngữ'];

// Trường đáp án của dự án (chỉ số bắt đầu từ 0); quy tắc đánh số của các trường khác (answer / đáp án...) phụ thuộc vào toàn bộ ngân hàng câu hỏi.
export const OWN_ANSWER_KEYS = ['correctIndices', 'correctIndex', 'correct_index', 'k'];
export const ANSWER_KEYS = ['answers', 'answer', 'correct', 'correctAnswer', 'correctAnswers', 'key', 'solution', 'đáp án đúng', 'đáp án', 'đáp án tham khảo'];

const BLOCK_BREAK = /<br\b[^>]*>|<\/(?:p|div|li|tr|h[1-6])\b[^>]*>/gi;
const TAG = /<\/?(?:p|br|div|span|b|i|u|s|strong|em|sub|sup|li|ul|ol|table|tbody|tr|td|th|h[1-6])\b[^>]*>/gi;
const OPTION_LABEL = /^\s*(?:\(\s*[A-Za-z\uFF21-\uFF3A]\s*\)|[A-Za-z\uFF21-\uFF3A]\s*[.:)])\s*/;

export function lookup(item: any, keys: string[]): any {
  // Tên trường không phân biệt hoa thường: Answer / ANSWER / answer đều tính
  const lower: Record<string, string> = {};
  for (const key of Object.keys(item)) lower[key.toLowerCase()] = key;
  for (const key of keys) {
    const hit = lower[key.toLowerCase()];
    if (hit !== undefined && item[hit] !== undefined && item[hit] !== null) return item[hit];
  }
  return undefined;
}

export function clean(value: any): string {
  return String(value ?? '')
    .replace(TAG, ' ')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&amp;/gi, '&')
    .replace(/\s+/g, ' ')
    .trim();
}

/** Giữ lại xuống dòng \n trong đề bài, giải thích, đáp án tham khảo và tiêu chí chấm (tương thích danh sách rich text và lời giải từng bước) */
export function cleanMultiline(value: any): string {
  return String(value ?? '')
    .replace(/\r\n?/g, '\n')
    .replace(BLOCK_BREAK, '\n')
    .replace(TAG, ' ')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&amp;/gi, '&')
    .split('\n')
    .map((line) => line.replace(/[^\S\n]+/g, ' ').trim())
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

export function textOf(value: any): string {
  if (value && typeof value === 'object') {
    return clean(value.text ?? value.content ?? value.label ?? value.value ?? value.option ?? value.title ?? value.name ?? '');
  }
  return clean(value);
}

export function stemOf(item: any): string {
  // Lấy trường không rỗng đầu tiên theo thứ tự STEM_KEYS: q / stem / question thường là đề bài hơn title
  return cleanMultiline(lookup(item, STEM_KEYS));
}

function optionImagesRawOf(item: any, rawList?: any[]): string[] {
  const explicit = lookup(item, OPTION_IMAGES_KEYS);
  if (Array.isArray(explicit)) return explicit.map(clean);
  if (Array.isArray(rawList) && rawList.some((o) => o && typeof o === 'object' && (o.image || o.img || o.imageUrl))) {
    return rawList.map((o) => (o && typeof o === 'object' ? clean(o.image ?? o.img ?? o.imageUrl ?? '') : ''));
  }
  return [];
}

function finishOptions(list: any[], rawOptImgs: string[] = []): { options: string[]; optionImages: string[] } {
  const options = list.map(textOf).map((option) => option.replace(OPTION_LABEL, ''));
  const optImgs = options.map((_, i) => clean(rawOptImgs[i] ?? ''));
  // Bỏ các lựa chọn rỗng ở đầu/cuối không có cả chữ lẫn ảnh; lựa chọn chỉ có ảnh vẫn phải giữ lại
  while (options.length && !options[0] && !optImgs[0]) { options.shift(); optImgs.shift(); }
  while (options.length && !options[options.length - 1] && !optImgs[options.length - 1]) { options.pop(); optImgs.pop(); }
  return { options, optionImages: optImgs.some(Boolean) ? optImgs : [] };
}

export function optionsAndImagesOf(item: any): { options: string[]; optionImages: string[] } {
  let raw = lookup(item, OPTION_KEYS);
  if (raw && typeof raw === 'object' && !Array.isArray(raw)) {
    // Khôi phục dạng {"A":"...","B":"..."} theo thứ tự chữ cái
    raw = Object.keys(raw).sort().map((key) => raw[key]);
  }
  if (Array.isArray(raw)) return finishOptions(raw, optionImagesRawOf(item, raw));
  // Một số ngân hàng tách lựa chọn thành optionA / optionB / lựa chọn A
  const lettered: string[] = [];
  for (const letter of 'ABCDEFGH') {
    const value = lookup(item, [`option${letter}`, `option_${letter}`, `lựa chọn ${letter}`, `phương án ${letter}`]);
    if (value === undefined || typeof value === 'object') break;
    lettered.push(value);
  }
  return lettered.length >= 2 ? finishOptions(lettered, optionImagesRawOf(item)) : { options: [], optionImages: [] };
}

function optionsOf(item: any): string[] {
  return optionsAndImagesOf(item).options;
}

function letterIndex(token: string): number {
  const s = token.trim();
  if (s.length !== 1) return -1;
  const code = s.toUpperCase().charCodeAt(0);
  if (code >= 0xff21 && code <= 0xff3a) return code - 0xff21; // Full-width A-Z
  if (code >= 65 && code <= 90) return code - 65;
  return -1;
}

export function boolOf(raw: any): boolean | null {
  if (typeof raw === 'boolean') return raw;
  if (Array.isArray(raw)) return raw.length === 1 ? boolOf(raw[0]) : null;
  const s = String(raw ?? '').trim().toLowerCase();
  if (['đúng', 'đ', 'có', 'phải', '√', '✓', 'v', 't', 'true', 'yes', 'y', '1'].includes(s)) return true;
  if (['sai', 's', 'không', '×', '✗', 'x', 'f', 'false', 'no', 'n', '0'].includes(s)) return false;
  return null;
}

// Ngoài dạng Đúng/Sai, "1"/"0" thường là số thứ tự hơn là đúng/sai
function boolWord(raw: any): boolean | null {
  if (typeof raw === 'boolean') return raw;
  const s = String(raw ?? '').trim().toLowerCase();
  if (['1', '0'].includes(s)) return null;
  return boolOf(s);
}

export function detectNumbering(items: any[]): 'zero' | 'one' {
  let sawZero = false;
  let sawMax = false;
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    if (lookup(item, OWN_ANSWER_KEYS) !== undefined) continue; // Trường của dự án luôn bắt đầu từ 0
    const raw = lookup(item, ANSWER_KEYS);
    const length = optionsOf(item).length;
    if (!length) continue;
    for (const token of Array.isArray(raw) ? raw : [raw]) {
      const n = typeof token === 'number' ? token : /^\d+$/.test(String(token ?? '').trim()) ? Number(token) : NaN;
      if (!Number.isFinite(n)) continue;
      if (n === 0) sawZero = true;
      if (n === length) sawMax = true; // Bằng số lượng lựa chọn thì chỉ có thể đếm từ 1
    }
  }
  return sawMax && !sawZero ? 'one' : 'zero';
}

export function parseSelection(raw: any, options: string[], numbering: 'zero' | 'one'): number[] {
  let tokens: any[];
  if (Array.isArray(raw)) tokens = raw;
  else if (typeof raw === 'number') tokens = [raw];
  else if (typeof raw === 'string') {
    const s = raw.trim();
    if (!s) return [];
    const exact = options.findIndex((option) => !!option && (option === s || option === s.replace(OPTION_LABEL, '').trim()));
    if (exact >= 0) return [exact];
    const plain = s.replace(/[()[\]\s]/g, '');
    // Chữ cái viết liền kiểu "ABD" / "ac"
    if (/^[A-Za-z\uFF21-\uFF3A\uFF41-\uFF5A]+$/.test(plain) && plain.length > 1) tokens = plain.split('');
    else if (/^[A-Za-z\uFF21-\uFF3A\uFF41-\uFF5A]$/.test(plain)) tokens = [plain];
    else tokens = s.split(/[,;/|&]+/).map((part) => part.trim()).filter(Boolean);
  } else return [];
  const indices: number[] = [];
  for (const token of tokens) {
    if (typeof token === 'number') {
      if (Number.isInteger(token)) indices.push(numbering === 'one' ? token - 1 : token);
      continue;
    }
    const s = String(token ?? '').trim();
    // "A" hoặc "A. Hà Nội" đều nhận là lựa chọn A
    const prefixMatch = s.match(/^\s*(?:\(\s*([A-Za-z\uFF21-\uFF3A])\s*\)|([A-Za-z\uFF21-\uFF3A])\s*[.:)])/);
    const bare = s.replace(OPTION_LABEL, '').trim();
    const letter = letterIndex(s) >= 0 ? letterIndex(s) : letterIndex(bare) >= 0 ? letterIndex(bare) : letterIndex(prefixMatch?.[1] || prefixMatch?.[2] || '');
    if (letter >= 0) { indices.push(letter); continue; }
    if (/^\d+$/.test(s)) { const n = Number(s); indices.push(numbering === 'one' ? n - 1 : n); continue; }
    // Một số ngân hàng ghi thẳng nội dung lựa chọn vào answer (trừ lựa chọn chỉ có ảnh)
    const byText = options.findIndex((option) => !!option && (option === s || option === bare));
    if (byText >= 0) indices.push(byText);
  }
  return [...new Set(indices.filter((index) => index >= 0 && index < options.length))];
}

export function answerTexts(raw: any): string[] {
  if (Array.isArray(raw)) return raw.map(textOf).filter(Boolean);
  const s = clean(raw);
  if (!s) return [];
  // Nhiều đáp án chấp nhận được thường ngăn cách bằng | hoặc ;
  return s.split(/[|;]/).map((part) => part.trim()).filter(Boolean);
}

export function languageOf(raw: any): string {
  const s = String(raw ?? '').trim().replace(/_/g, '-').toLowerCase();
  const map: Record<string, string> = {
    '': '', vi: 'vi-VN', 'vi-vn': 'vi-VN',
    zh: 'zh-CN', 'zh-cn': 'zh-CN', 'zh-hans': 'zh-CN',
    'zh-hk': 'zh-HK', 'zh-tw': 'zh-TW', 'zh-hant': 'zh-TW',
    en: 'en-US', 'en-us': 'en-US', 'en-gb': 'en-GB',
  };
  return map[s] ?? '';
}

export function difficultyOf(item: any): number {
  const raw = lookup(item, ['difficulty', 'độ khó', 'mức độ', 'stars', 'star']);
  const numeric = parseFloat(String(raw ?? ''));
  if (Number.isFinite(numeric)) return Math.min(5, Math.max(1, Math.round(numeric)));
  const word = String(raw ?? '').trim().toLowerCase();
  if (['dễ', 'easy', 'low'].includes(word)) return 2;
  if (['trung bình', 'vừa', 'medium', 'normal'].includes(word)) return 3;
  if (['khó', 'high', 'hard', 'difficult'].includes(word)) return 4;
  return 2;
}

export function typeOf(item: any, options: string[], answer: any, numbering: 'zero' | 'one'): string {
  const declared = lookup(item, ['type', 'dạng câu', 'loại', 'loại câu hỏi', 'questionType']);
  const key = String(declared ?? '').toLowerCase().replace(/[\s_\-]/g, '');
  if (key && QUESTION_TYPES[key]) return QUESTION_TYPES[key];
  if (key) {
    // Thường gặp kiểu chung chung như "choice", suy tiếp từ lựa chọn và đáp án
    if (options.length >= 2 && ['choice', 'chọn', 'pick'].includes(key)) {
      return parseSelection(answer, options, numbering).length > 1 ? 'multiple' : 'single';
    }
    throw new Error(`Dạng câu hỏi không được hỗ trợ: ${declared}`);
  }
  if (options.length >= 2) return parseSelection(answer, options, numbering).length > 1 ? 'multiple' : 'single';
  if (boolWord(answer) !== null) return 'boolean';
  if (clean(answer)) return 'text';
  throw new Error('Thiếu lựa chọn và đáp án, không thể xác định dạng câu hỏi');
}
