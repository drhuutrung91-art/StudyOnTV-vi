export type QuestionOrderMode = 'coverage' | 'wrong_first' | 'new_first' | 'random';

export type QuestionOrderFlags = {
  wrongFirst: boolean;
  newFirst: boolean;
  coverageFirst: boolean;
};

export const QUESTION_ORDER_OPTIONS: {
  value: QuestionOrderMode;
  label: string;
  preview: string;
}[] = [
  {
    value: 'coverage',
    label: 'Ưu tiên làm hết các câu chưa trả lời đúng (khuyên dùng)',
    preview: 'Các câu chưa từng làm đúng sẽ được ưu tiên ra trước, lần lượt luyện hết bộ đề để tránh lặp lại mãi một nhóm câu cũ',
  },
  {
    value: 'wrong_first',
    label: 'Làm lại các câu vừa sai trước',
    preview: 'Những câu mới làm sai sẽ xuất hiện lại đầu tiên, sau khi làm đúng mới đến các câu chưa làm đúng khác',
  },
  {
    value: 'new_first',
    label: 'Làm câu mới chưa gặp bao giờ trước',
    preview: 'Câu hỏi hoàn toàn mới chưa từng gặp được xếp đầu, hết câu mới mới luyện lại câu cũ và câu sai',
  },
  {
    value: 'random',
    label: 'Chọn ngẫu nhiên hoàn toàn',
    preview: 'Mỗi lần chọn ngẫu nhiên trong phạm vi, không phân biệt câu mới, câu cũ hay câu sai',
  },
];

/** Ánh xạ 3 cờ boolean tương thích bên dưới thành một chế độ thứ tự ra đề duy nhất dễ hiểu cho phụ huynh. */
export function resolveQuestionOrderMode(flags: Partial<QuestionOrderFlags>): QuestionOrderMode {
  if (flags.wrongFirst) return 'wrong_first';
  if (flags.newFirst) return 'new_first';
  if (flags.coverageFirst !== false) return 'coverage';
  return 'random';
}

export function questionOrderPatch(mode: QuestionOrderMode): QuestionOrderFlags {
  switch (mode) {
    case 'wrong_first':
      return { wrongFirst: true, newFirst: false, coverageFirst: true };
    case 'new_first':
      return { wrongFirst: false, newFirst: true, coverageFirst: true };
    case 'random':
      return { wrongFirst: false, newFirst: false, coverageFirst: false };
    case 'coverage':
    default:
      return { wrongFirst: false, newFirst: false, coverageFirst: true };
  }
}
