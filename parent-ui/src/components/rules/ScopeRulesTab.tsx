import type { ReactNode } from 'react';
import { BookOpen } from 'lucide-react';
import { toast } from 'sonner';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Field, FieldContent, FieldDescription, FieldGroup, FieldLabel, FieldSet, FieldTitle } from '@/components/ui/field';
import { Switch } from '@/components/ui/switch';
import type { Rules } from '@/schema';
import { Choice, FIELD_GROUP_CLASS, Panel } from './RulePrimitives';
import {
  QUESTION_ORDER_OPTIONS,
  questionOrderPatch,
  resolveQuestionOrderMode,
  type QuestionOrderMode,
} from './question-order';

type Props = {
  c: Rules;
  scopeSubjects: string[];
  scopeLevels: string[];
  scopeBanks: string[];
  gradeSubjectMode: boolean;
  setGradeSubjectMode: (value: boolean) => void;
  statusNode?: ReactNode;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
};

export default function ScopeRulesTab({
  c,
  scopeSubjects,
  scopeLevels,
  scopeBanks,
  gradeSubjectMode,
  setGradeSubjectMode,
  statusNode,
  change,
  toggle,
}: Props) {
  const inScope = (key: any, value: string) => Array.isArray((c as any)[key]) && (c as any)[key].includes(value);
  const toggleScope = (key: any, value: string) => {
    const list = Array.isArray((c as any)[key]) ? (c as any)[key] : [];
    change(key, list.includes(value) ? list.filter((v: string) => v !== value) : [...list, value]);
  };

  const gradeSubjects = (c.gradeSubjects || {}) as Record<string, string[]>;
  const gradeSubjectEntries = Object.entries(gradeSubjects);
  const allScopeLevels = Array.from(new Set([...scopeLevels, ...Object.keys(gradeSubjects)]));
  const gradeSubjectSummary = gradeSubjectEntries.length
    ? `Đã thiết lập ${gradeSubjectEntries.length} lớp: ${gradeSubjectEntries
        .map(([g, subs]) => `${g} (${subs.length ? subs.join(', ') : 'Tất cả môn'})`)
        .join(', ')}`
    : 'Hãy chọn các lớp bên dưới hoặc nhấn nút bên phải để sao chép lớp và môn ở trên vào';

  const orderMode = resolveQuestionOrderMode(c);
  const currentOrderInfo =
    QUESTION_ORDER_OPTIONS.find(item => item.value === orderMode) || QUESTION_ORDER_OPTIONS[0];

  const applyOrderMode = (mode: QuestionOrderMode) => {
    const patch = questionOrderPatch(mode);
    change('wrongFirst', patch.wrongFirst);
    change('newFirst', patch.newFirst);
    change('coverageFirst', patch.coverageFirst);
  };

  const toggleGradeInMap = (level: string) => {
    const next = { ...gradeSubjects };
    if (level in next) delete next[level];
    else next[level] = [];
    change('gradeSubjects', next);
  };

  const toggleSubjectInGrade = (level: string, subject: string) => {
    const current = Array.isArray(gradeSubjects[level]) ? gradeSubjects[level] : [];
    const nextSubs = current.includes(subject)
      ? current.filter(s => s !== subject)
      : [...current, subject];
    change('gradeSubjects', { ...gradeSubjects, [level]: nextSubs });
  };

  const importFromFlatScope = () => {
    const targetLevels = (c.quizLevels?.length ? c.quizLevels : scopeLevels).filter(Boolean);
    if (!targetLevels.length) {
      toast.error('Chưa có lớp nào trong bộ đề để nhập');
      return;
    }
    const targetSubjects = (c.quizSubjects || []).filter(Boolean);
    const next: Record<string, string[]> = {};
    targetLevels.forEach(lvl => {
      next[lvl] = [...targetSubjects];
    });
    change('gradeSubjects', next);
    toast.success(`Đã nhập ${targetLevels.length} lớp từ cài đặt hiện tại`);
  };

  return (
    <Panel title="Phạm vi & Thứ tự ra đề" icon={BookOpen} description="Nếu không chọn mục nào, mặc định lấy từ toàn bộ câu hỏi" status={statusNode}>
      <FieldSet className="gap-0">
        <FieldGroup className={FIELD_GROUP_CLASS}>
          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>Thứ tự ra đề</FieldTitle>
              <FieldDescription className="text-xs leading-5">
                {currentOrderInfo.preview}
                {c.spacedRepetitionEnabled ? ' (Đã bật «Tự động ôn tập»: câu cũ đến hạn ôn sẽ được xen kẽ ưu tiên)' : ''}
              </FieldDescription>
            </FieldContent>
            <Choice
              label="Thứ tự ra đề"
              value={orderMode}
              onChange={v => applyOrderMode(v as QuestionOrderMode)}
              options={QUESTION_ORDER_OPTIONS.map(item => [item.value, item.label])}
            />
          </Field>
          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>Cho phép trẻ tự chọn lớp</FieldTitle>
              <FieldDescription className="text-xs leading-5">
                Trước khi làm bài có thể chọn trong các lớp được phép, đang làm bài không thể đổi
              </FieldDescription>
            </FieldContent>
            {toggle('childSelectLevel')}
          </Field>
          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>Chọn bộ đề</FieldTitle>
              <FieldDescription className="text-xs leading-5">Chỉ lấy câu hỏi từ các bộ đề đã chọn, không chọn nghĩa là tất cả</FieldDescription>
            </FieldContent>
            <div className="flex min-w-0 flex-wrap gap-2">
              {scopeBanks.length ? (
                scopeBanks.map(v => (
                  <FieldLabel
                    key={v}
                    className="cursor-pointer rounded-lg border border-border/70 px-3 py-2 font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/5"
                  >
                    <Checkbox checked={inScope('quizBanks', v)} onCheckedChange={() => toggleScope('quizBanks', v)} />
                    <span>{v}</span>
                  </FieldLabel>
                ))
              ) : (
                <FieldDescription className="text-xs">Bộ đề chưa có câu hỏi nào</FieldDescription>
              )}
            </div>
          </Field>
          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>Mỗi lớp luyện các môn khác nhau</FieldTitle>
              <FieldDescription className="text-xs leading-5">
                Ví dụ: Lớp 3 chỉ luyện Tiếng Anh, Lớp 4 luyện Tiếng Việt, Toán, Tiếng Anh; tắt đi thì tất cả các lớp dùng chung một nhóm môn
              </FieldDescription>
            </FieldContent>
            <Switch
              aria-label="Mỗi lớp luyện các môn khác nhau"
              className="w-8! shrink-0"
              checked={gradeSubjectMode}
              onCheckedChange={checked => {
                setGradeSubjectMode(checked);
                if (!checked && Object.keys(gradeSubjects).length > 0) {
                  change('gradeSubjects', {});
                }
              }}
            />
          </Field>
          {gradeSubjectMode ? (
            <Field className="py-3.5">
              <div className="space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-border/70 bg-muted/35 px-3 py-2">
                  <p className="min-w-0 flex-1 text-xs leading-5 text-muted-foreground">{gradeSubjectSummary}</p>
                  {(scopeLevels.length > 0 || (c.quizLevels?.length || 0) > 0) && (
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      className="h-7 px-2 text-xs"
                      onClick={importFromFlatScope}
                    >
                      Sao chép lớp và môn ở trên
                    </Button>
                  )}
                </div>
                {allScopeLevels.length ? (
                  <div className="space-y-2">
                    {allScopeLevels.map(lvl => {
                      const enabled = lvl in gradeSubjects;
                      const chosenSubs = Array.isArray(gradeSubjects[lvl]) ? gradeSubjects[lvl] : [];
                      const levelSubjects = Array.from(new Set([...scopeSubjects, ...chosenSubs]));
                      return (
                        <div
                          key={lvl}
                          className={`rounded-lg border p-3 transition-colors ${
                            enabled ? 'border-primary/40 bg-primary/[0.03]' : 'border-border/70 bg-background'
                          }`}
                        >
                          <div className="flex flex-wrap items-center justify-between gap-2">
                            <FieldLabel className="cursor-pointer font-medium">
                              <Checkbox checked={enabled} onCheckedChange={() => toggleGradeInMap(lvl)} />
                              <span>{lvl}</span>
                            </FieldLabel>
                            {enabled && (
                              <Badge variant="secondary" className="text-[11px] font-normal">
                                {chosenSubs.length ? `Đã chọn ${chosenSubs.length} môn` : 'Tất cả môn'}
                              </Badge>
                            )}
                          </div>
                          {enabled && (
                            <div className="mt-2.5 space-y-1.5 border-t border-border/50 pt-2.5">
                              <p className="text-[11px] text-muted-foreground">
                                Chọn các môn muốn luyện cho lớp này (không chọn nghĩa là tất cả các môn của lớp đó):
                              </p>
                              {levelSubjects.length ? (
                                <div className="flex flex-wrap gap-2">
                                  {levelSubjects.map(sub => (
                                    <FieldLabel
                                      key={sub}
                                      className="cursor-pointer rounded-md border border-border/70 bg-background px-2.5 py-1.5 text-xs font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/10"
                                    >
                                      <Checkbox
                                        checked={chosenSubs.includes(sub)}
                                        onCheckedChange={() => toggleSubjectInGrade(lvl, sub)}
                                      />
                                      <span>{sub}</span>
                                    </FieldLabel>
                                  ))}
                                </div>
                              ) : (
                                <p className="text-xs text-muted-foreground">
                                  Bộ đề chưa có môn học nào, sẽ luyện toàn bộ câu hỏi của lớp này
                                </p>
                              )}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                ) : (
                  <FieldDescription className="text-xs">Bộ đề chưa có lớp nào</FieldDescription>
                )}
              </div>
            </Field>
          ) : (
            <>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Môn học</FieldTitle>
                  <FieldDescription className="text-xs leading-5">Chỉ lấy câu hỏi từ các môn đã chọn</FieldDescription>
                </FieldContent>
                <div className="flex min-w-0 flex-wrap gap-2">
                  {scopeSubjects.length ? (
                    scopeSubjects.map(v => (
                      <FieldLabel
                        key={v}
                        className="cursor-pointer rounded-lg border border-border/70 px-3 py-2 font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/5"
                      >
                        <Checkbox
                          checked={inScope('quizSubjects', v)}
                          onCheckedChange={() => toggleScope('quizSubjects', v)}
                        />
                        <span>{v}</span>
                      </FieldLabel>
                    ))
                  ) : (
                    <FieldDescription className="text-xs">Bộ đề chưa có môn học nào</FieldDescription>
                  )}
                </div>
              </Field>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Lớp</FieldTitle>
                </FieldContent>
                <div className="flex min-w-0 flex-wrap gap-2">
                  {scopeLevels.length ? (
                    scopeLevels.map(v => (
                      <FieldLabel
                        key={v}
                        className="cursor-pointer rounded-lg border border-border/70 px-3 py-2 font-normal transition-colors hover:bg-muted/40 has-data-[state=checked]:border-primary/40 has-data-[state=checked]:bg-primary/5"
                      >
                        <Checkbox
                          checked={inScope('quizLevels', v)}
                          onCheckedChange={() => toggleScope('quizLevels', v)}
                        />
                        <span>{v}</span>
                      </FieldLabel>
                    ))
                  ) : (
                    <FieldDescription className="text-xs">Bộ đề chưa có lớp nào</FieldDescription>
                  )}
                </div>
              </Field>
            </>
          )}
        </FieldGroup>
      </FieldSet>
    </Panel>
  );
}
