import { useEffect, useState, type ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { ChevronDown, Sparkles } from 'lucide-react';
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible';
import { Field, FieldContent, FieldDescription, FieldGroup, FieldSet, FieldTitle } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import type { Rules } from '@/schema';
import { Choice, FIELD_GROUP_CLASS, Panel } from './RulePrimitives';

const parseVideoLines = (text: string) =>
  text
    .split('\n')
    .map(s => s.trim())
    .filter(Boolean);

type Props = {
  form: UseFormReturn<Rules>;
  c: Rules;
  supervisionEnabled: boolean;
  statusNode?: ReactNode;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export default function TaskRulesTab({
  form,
  c,
  supervisionEnabled,
  statusNode,
  change,
  toggle,
  number,
}: Props) {
  const [videoText, setVideoText] = useState(() => (c.educationalVideos || []).join('\n'));
  const [videoFocused, setVideoFocused] = useState(false);
  const videosKey = (c.educationalVideos || []).join('\n');
  useEffect(() => {
    if (!videoFocused) setVideoText(videosKey);
  }, [videosKey, videoFocused]);

  const rewardAndQuotaFields = (
    <FieldGroup className={FIELD_GROUP_CLASS}>
      <Field orientation="responsive" className="py-3.5">
        <FieldContent>
          <FieldTitle>Thưởng khác nhau theo độ khó câu hỏi</FieldTitle>
          <FieldDescription className="text-xs leading-5">
            Khi tắt: mỗi lượt hoàn thành thưởng cố định N phút; khi bật: câu hỏi 1–5 sao sẽ thưởng số phút khác nhau cho mỗi câu đúng
          </FieldDescription>
        </FieldContent>
        {toggle('difficultyRewardEnabled')}
      </Field>

      {c.difficultyRewardEnabled ? (
        [1, 2, 3, 4, 5].map(star => (
          <Field key={star} orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>{'★'.repeat(star)} Thưởng mỗi câu (phút)</FieldTitle>
            </FieldContent>
            <Input
              className="w-24 text-center"
              aria-label={`Thưởng ${star} sao`}
              type="number"
              min={0.1}
              max={120}
              step={0.1}
              {...form.register(`difficultyRewards.${star}`, { valueAsNumber: true })}
            />
          </Field>
        ))
      ) : (
        <Field orientation="responsive" className="py-3.5">
          <FieldContent>
            <FieldTitle>Thời lượng thưởng mỗi lượt (phút)</FieldTitle>
            <FieldDescription className="text-xs leading-5">Thời gian được xem TV hoặc dùng máy tính bảng sau khi hoàn thành một lượt</FieldDescription>
          </FieldContent>
          {number('sessionMinutes', 1, 120)}
        </Field>
      )}

      <Field orientation="responsive" className="py-3.5">
        <FieldContent>
          <FieldTitle>Xem tối đa mỗi ngày (phút)</FieldTitle>
          <FieldDescription className="text-xs leading-5">Dùng hết sẽ không mở khóa nữa trong hôm nay, đặt lại lúc 0h sáng</FieldDescription>
        </FieldContent>
        <div className="flex items-center gap-3">
          {toggle('dailyLimitEnabled')}
          {c.dailyLimitEnabled && number('dailyMinutes', 1, 480)}
        </div>
      </Field>

      <Field orientation="responsive" className="py-3.5">
        <FieldContent>
          <FieldTitle>Số lượt hoàn thành tối đa mỗi ngày</FieldTitle>
          <FieldDescription className="text-xs leading-5">Đạt giới hạn sẽ không mở khóa nữa trong hôm nay</FieldDescription>
        </FieldContent>
        <div className="flex items-center gap-3">
          {toggle('roundsLimitEnabled')}
          {c.roundsLimitEnabled && number('roundsPerDay', 1, 100)}
        </div>
      </Field>
    </FieldGroup>
  );

  return (
    <Panel title="Làm bài & Phần thưởng" icon={Sparkles} status={statusNode}>
      <FieldSet className="gap-0">
        <FieldGroup className={FIELD_GROUP_CLASS}>
          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>Cách tính hoàn thành lượt</FieldTitle>
              <FieldDescription className="text-xs leading-5">
                {c.playMode === 'streak'
                  ? 'Trả lời sai giữa chừng sẽ đếm lại từ đầu, phải đúng liên tiếp đủ số câu mới đạt'
                  : c.playMode === 'count'
                    ? 'Cộng dồn đủ số câu đúng là đạt, trả lời sai không bị đếm lại từ đầu'
                    : c.playMode === 'practice'
                      ? 'Chỉ luyện tập không tính điểm và không cấp thời gian mở khóa'
                      : 'Làm xong cả lượt và đạt tỷ lệ đúng yêu cầu là hoàn thành'}
              </FieldDescription>
            </FieldContent>
            <Controller
              name="playMode"
              control={form.control}
              render={({ field }) => (
                <Choice
                  value={field.value}
                  onChange={field.onChange}
                  label="Cách tính hoàn thành lượt"
                  options={[
                    ['round', 'Làm hết một lượt đạt tỷ lệ'],
                    ['streak', 'Đúng liên tiếp N câu'],
                    ['count', 'Đúng cộng dồn N câu'],
                    ['practice', 'Luyện tự do (không tính điểm)'],
                  ]}
                />
              )}
            />
          </Field>

          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>
                {c.playMode === 'streak'
                  ? 'Mục tiêu đúng liên tiếp (câu)'
                  : c.playMode === 'count'
                    ? 'Mục tiêu đúng cộng dồn (câu)'
                    : 'Số câu mỗi lượt'}
              </FieldTitle>
            </FieldContent>
            {number('questionsPerRound', 1, 100)}
          </Field>

          <Field orientation="responsive" className="py-3.5">
            <FieldContent>
              <FieldTitle>Học thuộc trước khi làm</FieldTitle>
              <FieldDescription className="text-xs leading-5">
                Cho trẻ xem trước câu hỏi và đáp án để ghi nhớ, sau đó xáo trộn thứ tự để kiểm tra lại; phù hợp với từ vựng, thơ văn và kiến thức mới
              </FieldDescription>
            </FieldContent>
            {toggle('memorizeFirst')}
          </Field>

          {supervisionEnabled && rewardAndQuotaFields}
        </FieldGroup>
      </FieldSet>

      {!supervisionEnabled && (
        <Collapsible className="border-t border-border/60">
          <CollapsibleTrigger
            type="button"
            className="group flex items-center gap-1.5 py-3.5 text-xs text-muted-foreground transition-colors hover:text-foreground"
          >
            <ChevronDown className="size-3 transition-transform group-data-[state=open]:rotate-180" />
            Quy tắc thời lượng & phần thưởng (áp dụng khi chuyển sang «Làm bài trước, xem TV sau»)
          </CollapsibleTrigger>
          <CollapsibleContent>{rewardAndQuotaFields}</CollapsibleContent>
        </Collapsible>
      )}

      <Collapsible className="border-t border-border/60">
        <CollapsibleTrigger
          type="button"
          className="group flex items-center gap-1.5 py-3.5 text-xs text-muted-foreground transition-colors hover:text-foreground"
        >
          <ChevronDown className="size-3 transition-transform group-data-[state=open]:rotate-180" />
          Cài đặt làm bài & hiển thị khác
        </CollapsibleTrigger>
        <CollapsibleContent>
          <FieldSet className="gap-0">
            <FieldGroup className={FIELD_GROUP_CLASS}>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Nội dung học tập</FieldTitle>
                </FieldContent>
                <Controller
                  name="learningContent"
                  control={form.control}
                  render={({ field }) => (
                    <Choice
                      label="Nội dung học tập"
                      value={field.value}
                      onChange={field.onChange}
                      options={[
                        ['quiz', 'Làm câu hỏi'],
                        ['video', 'Video giáo dục'],
                        ['alternate', 'Xen kẽ video và câu hỏi'],
                      ]}
                    />
                  )}
                />
              </Field>

              {c.learningContent !== 'quiz' && (
                <>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Thời lượng học video mỗi lần (phút)</FieldTitle>
                    </FieldContent>
                    {number('videoMinutes', 1, 30)}
                  </Field>
                  <Field className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Liên kết trực tiếp video giáo dục</FieldTitle>
                      <FieldDescription className="text-xs leading-5">Mỗi dòng một địa chỉ HTTP/HTTPS</FieldDescription>
                    </FieldContent>
                    <Textarea
                      aria-label="Liên kết trực tiếp video giáo dục"
                      rows={4}
                      value={videoText}
                      onFocus={() => setVideoFocused(true)}
                      onChange={e => {
                        const raw = e.target.value;
                        setVideoText(raw);
                        change('educationalVideos', parseVideoLines(raw));
                      }}
                      onBlur={e => {
                        setVideoFocused(false);
                        setVideoText(parseVideoLines(e.target.value).join('\n'));
                      }}
                    />
                  </Field>
                </>
              )}

              {supervisionEnabled && (
                <>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Xem miễn phí mỗi ngày (phút)</FieldTitle>
                      <FieldDescription className="text-xs leading-5">Mỗi ngày được xem miễn phí vài phút trước rồi mới bắt đầu làm bài; 0 là không tặng</FieldDescription>
                    </FieldContent>
                    {number('dailyFreeMinutes', 0, 120)}
                  </Field>

                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Xem miễn phí mỗi lần bật máy (phút)</FieldTitle>
                      <FieldDescription className="text-xs leading-5">
                        Tặng vài phút khi bật máy hoặc đánh thức để tránh vừa bật TV đã bị khóa; 0 là không tặng
                      </FieldDescription>
                    </FieldContent>
                    {number('bootFreeMinutes', 0, 120)}
                  </Field>
                </>
              )}

              {c.bootFreeMinutes > 0 && (
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Thời gian chờ nhận miễn phí bật máy (phút)</FieldTitle>
                    <FieldDescription className="text-xs leading-5">
                      Khoảng cách tối thiểu giữa hai lần nhận phút miễn phí khi bật máy để tránh tắt bật liên tục; 0 là không giới hạn
                    </FieldDescription>
                  </FieldContent>
                  {number('bootFreeIntervalMinutes', 0, 1440)}
                </Field>
              )}

              {c.playMode === 'round' && (
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Tỷ lệ đúng tối thiểu để đạt (%)</FieldTitle>
                  </FieldContent>
                  <Controller
                    name="passRatio"
                    control={form.control}
                    render={({ field }) => (
                      <Input
                        className="w-24 text-center"
                        type="number"
                        min={1}
                        max={100}
                        aria-label="Tỷ lệ đúng tối thiểu để đạt"
                        value={Number.isFinite(field.value) ? Math.round(Number(field.value) * 100) : ''}
                        onChange={e =>
                          field.onChange(e.target.value === '' ? NaN : Number(e.target.value) / 100)
                        }
                      />
                    )}
                  />
                </Field>
              )}

              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Thời gian dừng xem giải thích khi sai (giây)</FieldTitle>
                  <FieldDescription className="text-xs leading-5">Dừng lại vài giây khi trả lời sai để trẻ đọc kỹ giải thích, tránh bấm bừa qua nhanh; 0 là không dừng</FieldDescription>
                </FieldContent>
                {number('wrongReviewSeconds', 0, 300)}
              </Field>

              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Tự động đổi câu mới sau khi làm sai</FieldTitle>
                  <FieldDescription className="text-xs leading-5">
                    Sau khi hết giờ xem giải thích sẽ tự động đổi sang câu khác, ưu tiên câu chưa gặp trong lượt này; nếu đặt 0 giây sẽ đổi ngay. Nếu phạm vi chỉ có 1 câu thì giữ nguyên câu đó. Có hiệu lực sau lượt này
                  </FieldDescription>
                </FieldContent>
                {toggle('wrongAnswerNext')}
              </Field>

              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Xáo trộn thứ tự lựa chọn</FieldTitle>
                  <FieldDescription className="text-xs leading-5">Xáo trộn thứ tự A/B/C/D để tránh trẻ học vẹt vị trí đáp án</FieldDescription>
                </FieldContent>
                {toggle('shuffleOptions')}
              </Field>

              {supervisionEnabled && (
                <>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Hiện đồng hồ thời gian còn lại ở góc màn hình</FieldTitle>
                      <FieldDescription className="text-xs leading-5">
                        Hiển thị số phút còn lại ở góc màn hình khi xem video; phút cuối cùng sẽ nhấp nháy
                      </FieldDescription>
                    </FieldContent>
                    {toggle('showCountdown')}
                  </Field>
                  {c.showCountdown && (
                    <Field orientation="responsive" className="py-3.5">
                      <FieldContent>
                        <FieldTitle>Vị trí đồng hồ đếm ngược</FieldTitle>
                        <FieldDescription className="text-xs leading-5">
                          Có thể tránh vị trí đồng hồ mặc định góc trên phải của TV hoặc phụ đề phía dưới
                        </FieldDescription>
                      </FieldContent>
                      <Controller
                        name="countdownPosition"
                        control={form.control}
                        render={({ field }) => (
                          <Choice
                            label="Vị trí đồng hồ đếm ngược"
                            value={field.value}
                            onChange={field.onChange}
                            options={[
                              ['top-right', 'Góc trên phải'],
                              ['top-left', 'Góc trên trái'],
                              ['bottom-right', 'Góc dưới phải'],
                              ['bottom-left', 'Góc dưới trái'],
                            ]}
                          />
                        )}
                      />
                    </Field>
                  )}
                </>
              )}

              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Cỡ chữ trang học tập (%)</FieldTitle>
                  <FieldDescription className="text-xs leading-5">75–200</FieldDescription>
                </FieldContent>
                {number('fontScale', 75, 200)}
              </Field>
            </FieldGroup>
          </FieldSet>
        </CollapsibleContent>
      </Collapsible>
    </Panel>
  );
}
