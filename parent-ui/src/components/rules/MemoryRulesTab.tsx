import type { ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { Repeat2 } from 'lucide-react';
import { ClearExtraPoolButton } from '@/components/ClearExtraPoolButton';
import { Field, FieldContent, FieldDescription, FieldGroup, FieldSet, FieldTitle } from '@/components/ui/field';
import type { Rules } from '@/schema';
import { Choice, FIELD_GROUP_CLASS, Panel } from './RulePrimitives';

type Props = {
  form: UseFormReturn<Rules>;
  c: Rules;
  state: any;
  sessionId: number;
  statusNode?: ReactNode;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export default function MemoryRulesTab({
  form,
  c,
  state,
  sessionId,
  statusNode,
  toggle,
  number,
}: Props) {
  return (
    <>
      <Panel title="Tự động ôn tập & Luyện thêm câu sai" icon={Repeat2} status={statusNode}>
        <FieldSet className="gap-0">
          <FieldGroup className={FIELD_GROUP_CLASS}>
            <Field orientation="responsive" className="py-3.5">
              <FieldContent>
                <FieldTitle>Tự động ôn tập câu cũ đúng hạn</FieldTitle>
                <FieldDescription className="text-xs leading-5">
                  Theo đường cong quên Ebbinghaus, tự động cho làm lại khi sắp quên; trả lời đúng càng chắc, khoảng cách ôn lần sau càng dài
                </FieldDescription>
              </FieldContent>
              {toggle('spacedRepetitionEnabled')}
            </Field>
            {c.spacedRepetitionEnabled && (
              <>
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Những câu nào cần tự động ôn tập</FieldTitle>
                    <FieldDescription className="text-xs leading-5">
                      Khi bộ đề lớn và chỉ muốn tập trung xử lý hết câu sai, hãy chọn «Chỉ ôn những câu từng làm sai»
                    </FieldDescription>
                  </FieldContent>
                  <Controller
                    name="spacedScope"
                    control={form.control}
                    render={({ field }) => (
                      <Choice
                        label="Những câu nào cần tự động ôn tập"
                        value={field.value || 'all'}
                        onChange={field.onChange}
                        options={[
                          ['all', 'Tất cả câu hỏi'],
                          ['wrong_only', 'Chỉ ôn những câu từng làm sai'],
                        ]}
                      />
                    )}
                  />
                </Field>
                <Field className="py-3.5">
                  <FieldDescription>
                    Đã đưa vào lịch ôn tập {state?.repetition?.studied || 0} câu, hôm nay đến hạn ôn {state?.repetition?.due || 0} câu.
                  </FieldDescription>
                </Field>
              </>
            )}
            <Field orientation="responsive" className="py-3.5">
              <FieldContent>
                <FieldTitle>Tự động thêm câu luyện khi làm sai</FieldTitle>
                <FieldDescription className="text-xs leading-5">
                  Cứ cộng dồn làm sai đủ số câu thì tự động tăng thêm câu luyện tập, tránh trẻ chọn bừa
                </FieldDescription>
              </FieldContent>
              {toggle('extraEnabled')}
            </Field>
            {c.extraEnabled && (
              <>
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Mỗi khi sai cộng dồn (câu)</FieldTitle>
                  </FieldContent>
                  {number('wrongThreshold', 1, 100)}
                </Field>
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Tự động luyện thêm (câu)</FieldTitle>
                  </FieldContent>
                  {number('extraQuestions', 1, 100)}
                </Field>
              </>
            )}
            <Field orientation="responsive" className="py-3.5">
              <FieldContent>
                <FieldTitle>Số câu chờ luyện thêm hiện tại</FieldTitle>
                <FieldDescription className="text-xs leading-5">
                  Còn {Number(state?.learning?.extraPool) || 0} câu chờ luyện thêm; khi tồn đọng quá nhiều có thể xóa về 0 ngay, không làm mất câu gốc hay lịch sử sai
                </FieldDescription>
              </FieldContent>
              <ClearExtraPoolButton sessionId={sessionId} count={Number(state?.learning?.extraPool) || 0} />
            </Field>
          </FieldGroup>
        </FieldSet>
      </Panel>
      <p className="text-xs leading-5 text-muted-foreground">
        Cài đặt đọc câu hỏi vui lòng vào
        <a className="mx-1 underline underline-offset-4" href="#/settings/speech">
          Cài đặt → Đọc to
        </a>
        .
      </p>
    </>
  );
}
