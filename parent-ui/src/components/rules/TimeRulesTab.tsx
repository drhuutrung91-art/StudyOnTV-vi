import type { ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { ChevronDown, Clock3 } from 'lucide-react';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Field, FieldContent, FieldDescription, FieldError, FieldGroup, FieldSet, FieldTitle } from '@/components/ui/field';
import { zoneOptions, type Rules } from '@/schema';
import TimePoints from '@/TimePoints';
import WatchWhitelistField from '@/WatchWhitelistField';
import WeekSchedule from '@/WeekSchedule';
import { Choice, FIELD_GROUP_CLASS, Panel } from './RulePrimitives';

type Props = {
  form: UseFormReturn<Rules>;
  c: Rules;
  supervisionEnabled: boolean;
  deviceData: any;
  statusNode?: ReactNode;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export default function TimeRulesTab({
  form,
  c,
  supervisionEnabled,
  deviceData,
  statusNode,
  change,
  toggle,
  number,
}: Props) {
  // SelectItem của Radix không nhận chuỗi rỗng, nên «Theo thiết bị» được thay bằng device trong control
  const zoneChoices = zoneOptions.map(([value, label]) => [value || 'device', label] as [string, string]);

  return (
    <>
      {!supervisionEnabled && (
        <Alert>
          <Clock3 />
          <AlertDescription className="flex flex-wrap items-center gap-3">
            <span>Hiện đang ở chế độ «Chỉ học tập, không khóa màn hình», sẽ không giới hạn thời gian xem TV hay máy tính bảng. Nếu muốn giới hạn thời lượng xem, hãy chuyển sang chế độ quản lý.</span>
            <Button
              type="button"
              size="sm"
              variant="outline"
              className="ms-auto"
              onClick={() => change('supervisionEnabled', true)}
            >
              Chuyển sang Làm bài trước, xem TV sau
            </Button>
          </AlertDescription>
        </Alert>
      )}
      <div className={supervisionEnabled ? 'space-y-5' : 'space-y-5 opacity-65'}>
        <Panel title="Khung giờ xem & Chống vượt rào" icon={Clock3} status={statusNode}>
          <FieldSet className="gap-0">
            <FieldGroup className={FIELD_GROUP_CLASS}>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Quản lý cả ngày</FieldTitle>
                  <FieldDescription className="text-xs leading-5">
                    Khi bật, cả ngày đều phải làm bài trước rồi mới xem; khi tắt, có thể mở «Lịch theo tuần» để sắp xếp tự do theo thứ và từng nửa giờ (ví dụ ngày thường 18:30–20:30, cuối tuần cả ngày)
                  </FieldDescription>
                </FieldContent>
                {toggle('allDay')}
              </Field>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Không cho xem TV sau giờ cố định (Giờ đi ngủ)</FieldTitle>
                  <FieldDescription className="text-xs leading-5">
                    Khóa TV vào buổi tối (ví dụ từ 21:00 đến 06:00 sáng hôm sau) để bé đi ngủ đúng giờ, kể cả khi vẫn còn phút thưởng
                  </FieldDescription>
                </FieldContent>
                {toggle('bedtimeEnabled')}
              </Field>
              {c.bedtimeEnabled && (
                <>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Cấm xem TV từ</FieldTitle>
                    </FieldContent>
                    <div className="flex flex-col items-end gap-1">
                      <Input
                        type="time"
                        aria-label="Cấm xem TV từ"
                        className="h-8 w-32"
                        value={c.bedtimeStart || '21:00'}
                        onChange={e => change('bedtimeStart', e.target.value)}
                      />
                      <FieldError>{form.formState.errors.bedtimeStart?.message as string}</FieldError>
                    </div>
                  </Field>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Mở lại vào buổi sáng lúc</FieldTitle>
                    </FieldContent>
                    <div className="flex flex-col items-end gap-1">
                      <Input
                        type="time"
                        aria-label="Mở lại vào buổi sáng lúc"
                        className="h-8 w-32"
                        value={c.bedtimeEnd || '06:00'}
                        onChange={e => change('bedtimeEnd', e.target.value)}
                      />
                      <FieldError>{form.formState.errors.bedtimeEnd?.message as string}</FieldError>
                    </div>
                  </Field>
                </>
              )}
              {!c.allDay && (
                <>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Xử lý các khung giờ chưa chọn</FieldTitle>
                      <FieldDescription className="text-xs leading-5">
                        Quyết định các ô màu xám trong lịch bên dưới sẽ khóa màn hình ngay hay không quản lý (xem tự do)
                      </FieldDescription>
                    </FieldContent>
                    <Controller
                      control={form.control}
                      name="scheduleMode"
                      render={({ field }) => (
                        <Choice
                          label="Xử lý các khung giờ chưa chọn"
                          value={field.value || 'allow'}
                          onChange={v => field.onChange(v)}
                          options={[
                            ['allow', 'Khung chưa chọn khóa ngay (không cho xem)'],
                            ['control', 'Khung chưa chọn không quản lý (xem tự do)'],
                          ]}
                        />
                      )}
                    />
                  </Field>
                  <WeekSchedule
                    value={c.weekSlots}
                    onChange={v => change('weekSlots', v)}
                    holidayMode={c.holidayMode || 'sunday'}
                    onHolidayMode={v => change('holidayMode', v)}
                    scheduleMode={c.scheduleMode || 'allow'}
                  />
                </>
              )}
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Nghỉ bắt buộc khi xem liên tục quá lâu</FieldTitle>
                  <FieldDescription className="text-xs leading-5">
                    Xem đủ thời gian đặt trước sẽ bắt buộc nghỉ để bảo vệ mắt; lúc tắt màn hình và làm bài không tính giờ, khởi động lại cũng không bỏ qua được
                  </FieldDescription>
                </FieldContent>
                {toggle('restEnabled')}
              </Field>
              {c.restEnabled && (
                <>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Xem liên tục bao lâu thì nghỉ (phút)</FieldTitle>
                    </FieldContent>
                    {number('restWatchMinutes', 1, 480)}
                  </Field>
                  <Field orientation="responsive" className="py-3.5">
                    <FieldContent>
                      <FieldTitle>Mỗi lần nghỉ bắt buộc (phút)</FieldTitle>
                    </FieldContent>
                    {number('restMinutes', 1, 120)}
                  </Field>
                </>
              )}
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Chặn trẻ vào «Cài đặt hệ thống» để gỡ ứng dụng hoặc đổi giờ</FieldTitle>
                  <FieldDescription className="text-xs leading-5">
                    Mặc định bật, chặn mở Cài đặt hệ thống và Quản lý ứng dụng; phụ huynh có thể nhập mật khẩu quản trị để vào tạm 2 phút (cần quyền Trợ năng hoặc Truy cập sử dụng)
                  </FieldDescription>
                </FieldContent>
                {toggle('blockSettingsDuringControl')}
              </Field>
              <Field orientation="responsive" className="py-3.5">
                <FieldContent>
                  <FieldTitle>Cho phép nhập mật khẩu mở khóa tạm trên màn hình khóa</FieldTitle>
                  <FieldDescription className="text-xs leading-5">
                    Hiển thị nút nhập mật khẩu trên màn hình làm bài, phụ huynh nhập mật khẩu quản trị có thể mở khóa tạm 30 phút
                  </FieldDescription>
                </FieldContent>
                {toggle('allowQuizUnlock')}
              </Field>
              <Field className="py-3.5">
                <FieldContent>
                  <FieldTitle>Ứng dụng không tính giờ</FieldTitle>
                  <FieldDescription className="text-xs leading-5">
                    Khi mở các ứng dụng này sẽ không trừ thời lượng xem và không hiện câu hỏi, phù hợp với phần mềm học trực tuyến hoặc trình bảo vệ màn hình (tối đa 100 ứng dụng)
                  </FieldDescription>
                  {!!(c.watchWhitelist && c.watchWhitelist.length > 0) &&
                    deviceData?.monitor &&
                    !deviceData.monitor.accessibility &&
                    !deviceData.monitor.usage && (
                      <p className="mt-1.5 text-xs leading-5 text-amber-600 dark:text-amber-400">
                        ⚠ Thiết bị hiện chưa bật «Truy cập sử dụng» và «Dịch vụ Trợ năng», hệ thống không thể nhận diện ứng dụng đang chạy nên danh sách cho phép tạm thời chưa có hiệu lực; hãy vào «Cài đặt → Thiết bị» để bật một trong hai quyền này.
                      </p>
                    )}
                </FieldContent>
                <Controller
                  name="watchWhitelist"
                  control={form.control}
                  render={({ field }) => (
                    <WatchWhitelistField value={field.value || []} onChange={field.onChange} />
                  )}
                />
              </Field>
            </FieldGroup>
            <details className="group border-t border-border/60">
              <summary className="flex cursor-pointer list-none items-center gap-1.5 py-3.5 text-xs text-muted-foreground transition-colors hover:text-foreground [&::-webkit-details-marker]:hidden">
                <ChevronDown className="size-3 transition-transform group-open:rotate-180" />
                Cài đặt tương thích nâng cao (bình thường không cần sửa)
              </summary>
              <FieldGroup className={FIELD_GROUP_CLASS}>
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Kết hợp tốc độ mạng để nhận diện đang xem video</FieldTitle>
                    <FieldDescription className="text-xs leading-5">
                      Một số TV không nhận diện được ứng dụng video. Khi bật, chỉ cần có âm thanh và lưu lượng tải mạng rõ rệt sẽ tính là đang xem video
                    </FieldDescription>
                  </FieldContent>
                  {toggle('trafficAssistEnabled')}
                </Field>
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Giữ chạy nền chống ngủ đông (dành riêng cho TV Xiaomi, v.v.)</FieldTitle>
                    <FieldDescription className="text-xs leading-5">
                      Giúp duy trì tính giờ nền không bị ngắt; nếu thấy một số dòng máy tính giờ bị sai lệch thì có thể thử tắt đi
                    </FieldDescription>
                  </FieldContent>
                  {toggle('backgroundAnchorEnabled')}
                </Field>
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Ép hiện câu hỏi toàn màn hình (chống bị che trên TV Hisense, v.v.)</FieldTitle>
                    <FieldDescription className="text-xs leading-5">
                      Phù hợp cho các dòng TV có cửa sổ nổi dễ bị hình ảnh video che khuất (như Hisense VIDAA)
                    </FieldDescription>
                  </FieldContent>
                  {toggle('forceFullscreenGate')}
                </Field>
                <Field orientation="responsive" className="py-3.5">
                  <FieldContent>
                    <FieldTitle>Múi giờ thiết bị</FieldTitle>
                    <FieldDescription className="text-xs leading-5">
                      Khung giờ sử dụng và thời điểm đặt lại lúc 0h hằng ngày đều tính theo múi giờ này.
                      {!c.timezone && deviceData?.timezone
                        ? ` Thiết bị hiện tại: ${deviceData.timezone}`
                        : ' Chỉnh ở đây nếu ở nước ngoài hoặc múi giờ thiết bị không chuẩn.'}
                    </FieldDescription>
                  </FieldContent>
                  <Choice
                    value={c.timezone || 'device'}
                    onChange={v => change('timezone', v === 'device' ? '' : v)}
                    options={zoneChoices}
                    label="Múi giờ thiết bị"
                  />
                </Field>
              </FieldGroup>
            </details>
          </FieldSet>
        </Panel>
        <Panel
          title="Khung giờ học trực tuyến & Miễn làm phiền cho người lớn"
          icon={Clock3}
          description="Khung giờ học trực tuyến có thể miễn hiện câu hỏi hoặc đặt hạn mức riêng; khung giờ người lớn sẽ không hiện câu hỏi (hỗ trợ qua nửa đêm)"
        >
          <TimePoints
            points={c.timePoints}
            exempt={c.exemptWindows}
            onPoints={v => change('timePoints', v)}
            onExempt={v => change('exemptWindows', v)}
          />
        </Panel>
      </div>
    </>
  );
}
