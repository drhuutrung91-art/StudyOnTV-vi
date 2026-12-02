// Tên trường trong các ngân hàng câu hỏi ngoài không thống nhất (question / đề bài / stem, options / lựa chọn, answer / đáp án...),
// trong khi máy chủ chỉ nhận bộ trường q / a / k / correctIndices.
// Phần này chuẩn hóa trước khi gửi và báo cáo theo số thứ tự câu nào bị bỏ qua, lý do bỏ qua.
import {
  ANSWER_KEYS,
  AUDIO_KEYS,
  BANK_KEYS,
  IMAGE_KEYS,
  IMAGES_KEYS,
  LANGUAGE_KEYS,
  LEVEL_KEYS,
  LISTEN_KEYS,
  OWN_ANSWER_KEYS,
  SUBJECT_KEYS,
  TIP_KEYS,
  answerTexts,
  boolOf,
  clean,
  cleanMultiline,
  detectNumbering,
  difficultyOf,
  languageOf,
  lookup,
  optionsAndImagesOf,
  parseSelection,
  stemOf,
  typeOf,
} from './question-import-parsers.ts';

export type ImportIssue = { index: number; reason: string };
export type BankImport = { items: any[]; issues: ImportIssue[]; total: number };

function normalizeItem(item: any, numbering: 'zero' | 'one'): any {
  if (!item || typeof item !== 'object' || Array.isArray(item)) throw new Error('Không phải là một đối tượng câu hỏi');
  const stem = stemOf(item);
  if (!stem) throw new Error('Thiếu đề bài (trường hợp lệ: q / question / đề bài)');
  if (stem.length > 5000) throw new Error('Đề bài vượt quá 5000 ký tự');
  const { options, optionImages } = optionsAndImagesOf(item);
  const ownAnswer = lookup(item, OWN_ANSWER_KEYS);
  const answer = ownAnswer !== undefined ? ownAnswer : lookup(item, ANSWER_KEYS);
  const answerNumbering = ownAnswer !== undefined ? 'zero' : numbering;
  const type = typeOf(item, options, answer, answerNumbering);
  const out: any = { q: stem, type, difficulty: difficultyOf(item) };
  // Giữ id khi xuất rồi nhập lại, nhập trùng cùng ngân hàng sẽ ghi đè thay vì thêm bản sao
  const id = clean(lookup(item, ['id']));
  if (id) out.id = id;

  if (type === 'boolean') {
    // Dự án dùng k biểu thị chỉ số lựa chọn: 0 = Đúng, 1 = Sai
    const correct = typeof answer === 'number' ? answer === 0 : boolOf(answer);
    if (correct === null) throw new Error('Câu Đúng/Sai thiếu đáp án đúng (Đúng / Sai)');
    out.a = ['Đúng', 'Sai'];
    out.k = correct ? 0 : 1;
  } else if (type === 'text') {
    const answers = answerTexts(answer);
    if (!answers.length) throw new Error('Câu điền khuyết thiếu đáp án');
    out.answers = answers;
  } else if (type === 'subjective') {
    const model = cleanMultiline(lookup(item, ['modelAnswer', 'referenceAnswer', 'đáp án tham khảo', 'đáp án mẫu', 'đáp án']) ?? answer);
    out.modelAnswer = model;
    const rubric = cleanMultiline(lookup(item, ['rubric', 'tiêu chí chấm', 'hướng dẫn chấm']));
    if (rubric) out.rubric = rubric;
  } else {
    if (options.length < 2) throw new Error('Câu trắc nghiệm cần ít nhất 2 lựa chọn');
    if (options.length > 8) throw new Error(`Có ${options.length} lựa chọn, tối đa hỗ trợ 8 lựa chọn`);
    if (options.some((o, i) => !o && !optionImages[i])) throw new Error('Chữ và ảnh của lựa chọn không được cùng trống');
    out.a = options;
    if (optionImages.length) out.optionImages = optionImages;
    const indices = parseSelection(answer, options, answerNumbering);
    if (!indices.length) throw new Error('Thiếu đáp án đúng hoặc đáp án không khớp lựa chọn (trường hợp lệ: k / correctIndices / answer)');
    if (type === 'multiple') out.correctIndices = indices.sort((a, b) => a - b);
    else out.k = indices[0];
  }

  const tip = cleanMultiline(lookup(item, TIP_KEYS));
  if (tip) out.tip = tip;
  const subject = clean(lookup(item, SUBJECT_KEYS));
  if (subject) out.subject = subject;
  const level = clean(lookup(item, LEVEL_KEYS));
  if (level) out.level = level;
  const bank = clean(lookup(item, BANK_KEYS));
  if (bank) out.bank = bank.slice(0, 64);
  const rawImages = lookup(item, IMAGES_KEYS);
  const images = Array.isArray(rawImages) ? rawImages.map(clean).filter(Boolean).slice(0, 4) : [];
  const image = clean(lookup(item, IMAGE_KEYS)) || images[0] || '';
  if (image) out.image = image;
  if (images.length) out.images = images;
  const audio = clean(lookup(item, AUDIO_KEYS));
  if (audio) out.audio = audio;
  const listen = clean(lookup(item, LISTEN_KEYS)).slice(0, 1000);
  if (listen) out.listen = listen;
  // Ưu tiên văn bản nghe: thiết bị không nhận đồng thời địa chỉ âm thanh, khi nhập bỏ audio thừa
  if (listen) delete (out as any).audio;
  const listenTimes = Number(lookup(item, ['listenTimes', 'số lần phát']));
  if (listen && listenTimes >= 1 && listenTimes <= 5) out.listenTimes = Math.floor(listenTimes);
  const listenRequired = lookup(item, ['listenRequired', 'bắt buộc phát', 'bắt buộc nghe']);
  if (listen && typeof listenRequired === 'boolean') out.listenRequired = listenRequired;
  const listenRate = Number(lookup(item, ['listenRate', 'tốc độ đọc']));
  if (listen && listenRate >= 0.7 && listenRate <= 1.5) out.listenRate = listenRate;
  const language = lookup(item, LANGUAGE_KEYS);
  if (language !== undefined) out.language = languageOf(language);
  const rawEnabled = lookup(item, ['enabled', 'bật', 'kích hoạt']);
  if (rawEnabled === false) out.enabled = false;
  return out;
}

function unwrap(input: any): any[] {
  if (Array.isArray(input)) return input;
  if (!input || typeof input !== 'object') return [];
  // {"banks":[{"name":"...","questions":[...]}...]}: gắn tên ngân hàng vào từng câu hỏi
  if (Array.isArray(input.banks)) {
    const out: any[] = [];
    for (const bank of input.banks) {
      if (!bank || typeof bank !== 'object') continue;
      const list = Array.isArray(bank.questions) ? bank.questions : Array.isArray(bank.items) ? bank.items : [];
      const name = clean(bank.name ?? bank.title ?? bank.bank ?? '');
      for (const question of list) {
        out.push(name && question && typeof question === 'object' && !question.bank ? { ...question, bank: name } : question);
      }
    }
    if (out.length) return out;
  }
  for (const key of ['items', 'questions', 'list', 'data', 'bộ đề', 'câu hỏi', 'danh sách']) {
    const value = input[key];
    if (Array.isArray(value)) return value;
    if (value && typeof value === 'object') {
      const nested = unwrap(value);
      if (nested.length) return nested;
    }
  }
  return [input];
}

export function parseBankJson(raw: string): any {
  const text = raw.replace(/^\uFEFF/, '').trim();
  try {
    return JSON.parse(text);
  } catch (error) {
    // Một số ngân hàng xuất dưới dạng JSONL mỗi dòng một câu
    const lines = text.split(/\r?\n/).map((line) => line.trim()).filter(Boolean);
    if (lines.length > 1) {
      try {
        return lines.map((line) => JSON.parse(line));
      } catch {
        /* rơi xuống báo lỗi bên dưới */
      }
    }
    throw new Error(`Định dạng JSON không hợp lệ: ${(error as Error).message}`);
  }
}

export function normalizeBank(input: any): BankImport {
  const raw = unwrap(input);
  const numbering = detectNumbering(raw);
  const items: any[] = [];
  const issues: ImportIssue[] = [];
  raw.forEach((item, index) => {
    try {
      items.push(normalizeItem(item, numbering));
    } catch (error: any) {
      issues.push({ index: index + 1, reason: error?.message || 'Không nhận diện được định dạng' });
    }
  });
  return { items, issues, total: raw.length };
}
