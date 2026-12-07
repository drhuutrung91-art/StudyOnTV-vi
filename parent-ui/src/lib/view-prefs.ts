import { useEffect, useState } from 'react';

const PREFIX = 'studyontv.view.';

/** Đọc tùy chọn giao diện đã lưu cục bộ (bộ lọc, tab đang chọn...); trả về mặc định khi thiếu hoặc lỗi. */
export function loadViewPref<T>(
  key: string,
  fallback: T,
  validate?: (value: unknown) => value is T,
): T {
  try {
    const raw = window.localStorage.getItem(PREFIX + key);
    if (raw == null) return fallback;
    const parsed = JSON.parse(raw);
    if (validate) return validate(parsed) ? parsed : fallback;
    if (parsed !== null && typeof parsed === typeof fallback && !Array.isArray(parsed)) {
      if (typeof fallback === 'object' && fallback !== null) {
        return { ...(fallback as Record<string, unknown>), ...(parsed as Record<string, unknown>) } as T;
      }
      return parsed as T;
    }
    return fallback;
  } catch {
    return fallback;
  }
}

export function saveViewPref<T>(key: string, value: T): void {
  try {
    window.localStorage.setItem(PREFIX + key, JSON.stringify(value));
  } catch {
    // Bỏ qua lỗi lưu trữ ở chế độ riêng tư
  }
}

/** Ghi nhớ bộ lọc và tab đang chọn của trang quản trị để không bị đặt lại khi chuyển trang hoặc tải lại. */
export function useViewPref<T>(
  key: string,
  fallback: T,
  validate?: (value: unknown) => value is T,
): [T, (next: T | ((prev: T) => T)) => void] {
  const [value, setValue] = useState<T>(() => loadViewPref(key, fallback, validate));
  useEffect(() => {
    saveViewPref(key, value);
  }, [key, value]);
  return [value, setValue];
}
