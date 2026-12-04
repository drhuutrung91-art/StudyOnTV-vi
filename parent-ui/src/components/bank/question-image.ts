/** Nén ảnh phía client: giới hạn cạnh tối đa và chuyển sang WebP / JPEG Data URL để không vượt quá giới hạn 500KB của backend */
export async function compressImageFile(file: File): Promise<string> {
  const isHeic =
    /heic|heif/i.test(file.type || '') || /\.(heic|heif)$/i.test(file.name || '');
  if (!file.type.startsWith('image/') && !isHeic) {
    throw new Error('Vui lòng chọn tệp hình ảnh');
  }
  const url = URL.createObjectURL(file);
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () =>
        reject(
          new Error(
            isHeic
              ? 'Trình duyệt hiện tại không hỗ trợ đọc trực tiếp ảnh HEIC/HEIF, vui lòng chuyển sang JPG/PNG hoặc chụp ảnh màn hình rồi dán trực tiếp'
              : 'Đọc ảnh thất bại, vui lòng kiểm tra định dạng ảnh có được hỗ trợ và không bị hỏng',
          ),
        );
      el.src = url;
    });
    const encode = (maxEdge: number, quality: number, mime: string) => {
      const ratio = Math.min(1, maxEdge / Math.max(img.naturalWidth || 1, img.naturalHeight || 1));
      const w = Math.max(1, Math.round((img.naturalWidth || 1) * ratio));
      const h = Math.max(1, Math.round((img.naturalHeight || 1) * ratio));
      const canvas = document.createElement('canvas');
      try {
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        if (!ctx) throw new Error('Trình duyệt không hỗ trợ nén ảnh bằng canvas');
        if (mime === 'image/jpeg') {
          ctx.fillStyle = '#ffffff';
          ctx.fillRect(0, 0, w, h);
        }
        ctx.drawImage(img, 0, 0, w, h);
        const dataUrl = canvas.toDataURL(mime, quality);
        return dataUrl.startsWith('data:' + mime) ? dataUrl : '';
      } finally {
        canvas.width = 0;
        canvas.height = 0;
      }
    };
    const attempts: [number, number, string][] = [
      [1200, 0.84, 'image/webp'],
      [1200, 0.82, 'image/jpeg'],
      [960, 0.72, 'image/jpeg'],
      [720, 0.62, 'image/jpeg'],
    ];
    for (const [edge, quality, mime] of attempts) {
      const dataUrl = encode(edge, quality, mime);
      if (dataUrl && dataUrl.length <= 450000) return dataUrl;
    }
    throw new Error('Ảnh quá lớn, sau khi nén vẫn vượt giới hạn, vui lòng cắt nhỏ rồi thử lại');
  } finally {
    URL.revokeObjectURL(url);
  }
}

export function formatImageHint(src: string): string {
  if (src.startsWith('/api/media/') || src.startsWith('/assets/img/')) return 'Ảnh nội bộ';
  if (src.startsWith('data:image/')) {
    const kb = Math.max(1, Math.round((src.length * 3) / 4 / 1024));
    return `${kb} KB`;
  }
  return 'Ảnh liên kết ngoài';
}
