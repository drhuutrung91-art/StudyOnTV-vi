import { AlertTriangle, Brain, Sparkles } from 'lucide-react';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { FieldDescription } from '@/components/ui/field';
import type { AiGeneratePreset } from '@/components/bank/AiGenerateDialog';
import { answerOf, MathText } from '@/components/bank/shared';
import { accuracyTone, clampPercent, toNumber } from './record-metrics';

type Props = {
  maturity: { unseen: number; learning: number; young: number; mature: number; total: number };
  bySubject: any[];
  hardQuestions: any[];
  onSelectAiPreset: (preset: AiGeneratePreset) => void;
};

export default function LearningDiagnosisSection({
  maturity,
  bySubject,
  hardQuestions,
  onSelectAiPreset,
}: Props) {
  const { unseen: matUnseen, learning: matLearning, young: matYoung, mature: matMature, total: matTotal } = maturity;

  return (
    <>
      <Card className="gap-0 overflow-hidden py-0 shadow-sm">
        <CardHeader className="border-b border-border/70 px-4 py-3 sm:px-5">
          <CardTitle className="flex items-center gap-2 text-sm">
            <Brain className="size-4 text-muted-foreground" />
            Phân bố mức độ nắm vững câu hỏi
          </CardTitle>
          <CardDescription className="col-span-full text-xs">
            Phân loại theo mức độ ghi nhớ: Chưa tiếp xúc → Mới học (ôn lại trong 1 ngày) → Đang củng cố (ôn lại sau 1–20 ngày) → Đã nhớ kỹ (từ 21 ngày trở lên)
          </CardDescription>
          <CardAction>
            <Badge variant="outline" className="font-normal tabular-nums">
              Tổng {matTotal} câu
            </Badge>
          </CardAction>
        </CardHeader>
        <CardContent className="space-y-4 px-4 py-5 sm:px-5">
          {matTotal === 0 ? (
            <FieldDescription className="py-6 text-center">
              Bộ đề chưa có câu hỏi, sau khi thêm câu hỏi và bắt đầu luyện tập sẽ tự động tạo biểu đồ mức độ ghi nhớ
            </FieldDescription>
          ) : (
            <>
              <div
                className="flex h-3.5 w-full overflow-hidden rounded-full bg-muted/60"
                role="img"
                aria-label="Thanh tỷ lệ 4 giai đoạn ghi nhớ"
              >
                {[
                  { key: 'mature', count: matMature, cls: 'bg-emerald-500', label: 'Đã nhớ kỹ' },
                  { key: 'young', count: matYoung, cls: 'bg-sky-500', label: 'Đang củng cố' },
                  { key: 'learning', count: matLearning, cls: 'bg-amber-500', label: 'Mới học' },
                  { key: 'unseen', count: matUnseen, cls: 'bg-slate-300 dark:bg-slate-600', label: 'Chưa tiếp xúc' },
                ].map(seg =>
                  seg.count > 0 ? (
                    <span
                      key={seg.key}
                      title={`${seg.label}: ${seg.count} câu (${Math.round((seg.count * 100) / matTotal)}%)`}
                      className={`h-full transition-[width] duration-500 ${seg.cls}`}
                      style={{ width: `${(seg.count / matTotal) * 100}%` }}
                    />
                  ) : null,
                )}
              </div>
              <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-4">
                {[
                  { label: 'Đã nhớ kỹ', desc: 'Khoảng cách ≥ 21 ngày', count: matMature, dot: 'bg-emerald-500' },
                  { label: 'Đang củng cố', desc: 'Khoảng cách 1–20 ngày', count: matYoung, dot: 'bg-sky-500' },
                  { label: 'Giai đoạn mới học', desc: 'Vừa tiếp xúc / học lại', count: matLearning, dot: 'bg-amber-500' },
                  { label: 'Chưa tiếp xúc', desc: 'Chưa từng được ra', count: matUnseen, dot: 'bg-slate-400' },
                ].map(item => (
                  <div key={item.label} className="rounded-lg border border-border/70 px-3 py-2.5">
                    <div className="flex items-center gap-1.5 text-xs font-medium">
                      <span className={`size-2 rounded-full ${item.dot}`} />
                      <span>{item.label}</span>
                    </div>
                    <div className="mt-1.5 flex items-baseline justify-between gap-1 tabular-nums">
                      <span className="text-lg font-semibold">{item.count}</span>
                      <span className="text-[11px] text-muted-foreground">
                        {Math.round((item.count * 100) / matTotal)}%
                      </span>
                    </div>
                    <div className="mt-0.5 text-[11px] text-muted-foreground">{item.desc}</div>
                  </div>
                ))}
              </div>
            </>
          )}
        </CardContent>
      </Card>

      <Card className="gap-0 overflow-hidden py-0 shadow-sm">
        <CardHeader className="border-b border-border/70 px-4 py-3 sm:px-5">
          <CardTitle className="flex items-center gap-2 text-sm">
            <Sparkles className="size-4 text-primary" />
            Mức độ nắm vững & Chẩn đoán điểm yếu theo môn
          </CardTitle>
          <CardDescription className="col-span-full text-xs">
            Tự động phát hiện môn có tỷ lệ đúng thấp và nhiều câu sai; nhấn «AI tạo đề củng cố tương tự» để tạo nhanh câu hỏi biến thể đúng vào điểm yếu.
          </CardDescription>
        </CardHeader>
        <CardContent className="divide-y divide-border/70 px-4 sm:px-5">
          {bySubject.length === 0 ? (
            <FieldDescription className="py-10 text-center">
              Chưa có dữ liệu trả lời theo môn, sau khi làm bài sẽ hiển thị mức độ nắm vững và điểm yếu theo từng môn
            </FieldDescription>
          ) : (
            bySubject.map((item: any, idx: number) => {
              const subj = String(item.subject || item.name || 'Chưa phân loại');
              const total = Math.max(0, toNumber(item.total));
              const answered = Math.max(0, toNumber(item.answered));
              const acc = clampPercent(item.accuracy);
              const mastered = Math.max(0, toNumber(item.mastered ?? item.covered));
              const wrong = Math.max(0, toNumber(item.wrong ?? item.wrongCount));
              const isWeak = wrong > 0 || (answered >= 3 && acc < 80);
              const tone = accuracyTone(acc, answered > 0);
              return (
                <div key={`${subj}-${idx}`} className="space-y-2.5 py-4">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <span className="text-sm font-semibold">{subj}</span>
                      <Badge variant="outline" className="text-[11px] font-normal tabular-nums">
                        Đã nắm {mastered}/{total} câu
                      </Badge>
                      {wrong > 0 && (
                        <Badge variant="destructive" className="text-[11px] font-normal tabular-nums">
                          {wrong} câu sai
                        </Badge>
                      )}
                      {answered > 0 && (
                        <span className={`text-xs font-medium tabular-nums ${tone.text}`}>
                          Tỷ lệ đúng {acc}%
                        </span>
                      )}
                    </div>
                    <Button
                      type="button"
                      size="sm"
                      variant={isWeak ? 'default' : 'outline'}
                      className="h-7 gap-1 px-2.5 text-xs"
                      onClick={() =>
                        onSelectAiPreset({
                          fromWrongBook: wrong > 0,
                          subject: subj === 'Chưa phân loại' ? '' : subj,
                          topic: wrong > 0 ? '' : `Luyện tập củng cố kiến thức hay sai môn ${subj}`,
                          bank: wrong > 0 ? `Biến thể câu sai ${subj}` : 'Bộ đề mặc định',
                        })
                      }
                    >
                      <Sparkles className="size-3.5" />
                      ✨ AI tạo đề củng cố tương tự
                    </Button>
                  </div>
                  <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                    <div className="space-y-1">
                      <div className="flex justify-between text-[11px] text-muted-foreground">
                        <span>Tỷ lệ trả lời đúng</span>
                        <span className="tabular-nums">
                          {answered > 0 ? `${acc}% (${answered} lượt làm)` : 'Chưa làm bài'}
                        </span>
                      </div>
                      <div className="h-1.5 w-full overflow-hidden rounded-full bg-muted/65">
                        <span
                          className={`block h-full rounded-full ${tone.dot}`}
                          style={{ width: `${answered > 0 ? acc : 0}%` }}
                        />
                      </div>
                    </div>
                    <div className="space-y-1">
                      <div className="flex justify-between text-[11px] text-muted-foreground">
                        <span>Tiến độ nắm vững bộ đề</span>
                        <span className="tabular-nums">
                          {total > 0 ? `${Math.round((mastered * 100) / total)}%` : '0%'}
                        </span>
                      </div>
                      <div className="h-1.5 w-full overflow-hidden rounded-full bg-muted/65">
                        <span
                          className="block h-full rounded-full bg-primary"
                          style={{ width: `${total > 0 ? Math.min(100, (mastered * 100) / total) : 0}%` }}
                        />
                      </div>
                    </div>
                  </div>
                </div>
              );
            })
          )}
        </CardContent>
      </Card>

      <Card className="gap-0 overflow-hidden py-0 shadow-sm">
        <CardHeader className="border-b border-border/70 px-4 py-3 sm:px-5">
          <CardTitle className="flex items-center gap-2 text-sm">
            <AlertTriangle className="size-4 text-rose-500" />
            Top câu hay sai nhiều lần
          </CardTitle>
          <CardDescription className="col-span-full text-xs">
            Ưu tiên hiển thị các câu trẻ làm sai lặp lại; nên bật «Học thuộc trước khi làm» trên thiết bị hoặc tạo biến thể cho từng câu.
          </CardDescription>
        </CardHeader>
        <CardContent className="divide-y divide-border/70 px-4 sm:px-5">
          {hardQuestions.length === 0 ? (
            <FieldDescription className="py-10 text-center">
              🎉 Tuyệt vời! Hiện không có câu hỏi nào bị sai lặp lại nhiều lần
            </FieldDescription>
          ) : (
            hardQuestions.slice(0, 10).map((q: any, idx: number) => {
              const wrongTimes = Math.max(
                1,
                toNumber(
                  q.wrongTimes ??
                    q.wrongCount ??
                    q.wrong ??
                    q.incorrect ??
                    toNumber(q.answered) - toNumber(q.correct),
                ),
              );
              const attempts = Math.max(wrongTimes, toNumber(q.answered ?? q.attempts));
              const acc = clampPercent(
                q.accuracy ?? (attempts > 0 ? ((attempts - wrongTimes) * 100) / attempts : 0),
              );
              const ansText = q.answerDisplay || answerOf(q);
              return (
                <div key={q.id || idx} className="py-3.5">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="flex min-w-0 flex-1 items-start gap-2.5">
                      <Badge variant="destructive" className="mt-0.5 shrink-0 tabular-nums">
                        Sai {wrongTimes} lần
                      </Badge>
                      <div className="min-w-0 flex-1">
                        <MathText
                          text={q.q || '(Nội dung câu hỏi)'}
                          className="whitespace-pre-wrap text-sm font-medium leading-6"
                        />
                        <div className="mt-1 flex flex-wrap items-center gap-x-2.5 gap-y-1 text-xs text-muted-foreground">
                          {q.subject && <span>{q.subject}</span>}
                          {q.level && <span>· {q.level}</span>}
                          <span>
                            Làm {attempts} lần · Đúng {acc}%
                          </span>
                        </div>
                      </div>
                    </div>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="h-7 shrink-0 gap-1 px-2.5 text-xs"
                      onClick={() =>
                        onSelectAiPreset({
                          fromWrongBook: true,
                          subject: q.subject || '',
                          level: q.level || '',
                          bank: q.bank ? `${q.bank}-Biến thể` : 'Bộ đề củng cố câu sai',
                          topic: `${q.subject ? q.subject + ' ' : ''}Củng cố biến thể cùng dạng bài`.trim(),
                          extra: `Hãy tạo một vài câu hỏi biến thể đổi số liệu / đổi cách hỏi xoay quanh kiến thức trọng tâm của câu hay sai này: «${String(q.q || '').slice(0, 120)}»`,
                        })
                      }
                    >
                      <Sparkles className="size-3 text-primary" />
                      Tạo câu biến thể
                    </Button>
                  </div>
                  <Accordion type="single" collapsible className="mt-1">
                    <AccordionItem value="detail" className="border-0">
                      <AccordionTrigger className="py-1.5 text-xs text-muted-foreground hover:no-underline">
                        Xem giải thích và gợi ý
                      </AccordionTrigger>
                      <AccordionContent className="space-y-1.5 rounded-lg bg-muted/40 p-3 text-xs">
                        {ansText && (
                          <MathText
                            text={'Đáp án đúng: ' + ansText}
                            className="font-medium text-emerald-700 dark:text-emerald-400"
                          />
                        )}
                        {q.tip ? (
                          <MathText
                            text={'Giải thích: ' + q.tip}
                            className="whitespace-pre-wrap leading-5 text-muted-foreground"
                          />
                        ) : (
                          <p className="text-muted-foreground">
                            Chưa có giải thích, bạn có thể tìm câu này ở trang Bộ đề để bổ sung mẹo nhớ hoặc nhấn «Tạo câu biến thể» ở góc trên phải.
                          </p>
                        )}
                      </AccordionContent>
                    </AccordionItem>
                  </Accordion>
                </div>
              );
            })
          )}
        </CardContent>
      </Card>
    </>
  );
}
