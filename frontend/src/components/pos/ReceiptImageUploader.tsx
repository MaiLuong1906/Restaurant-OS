'use client';

import * as React from 'react';
import { Camera, Eye, Loader2, Trash2, Upload, X } from 'lucide-react';
import { storageService, validateImageFile } from '@/services/storageService';

interface ReceiptImageUploaderProps {
  value: string;
  onChange: (url: string) => void;
  onUploadingChange?: (uploading: boolean) => void;
  disabled?: boolean;
}

export function ReceiptImageUploader({
  value,
  onChange,
  onUploadingChange,
  disabled = false,
}: ReceiptImageUploaderProps) {
  const fileInputRef = React.useRef<HTMLInputElement>(null);
  const cameraInputRef = React.useRef<HTMLInputElement>(null);
  const [uploading, setUploading] = React.useState(false);
  const [error, setError] = React.useState<string | null>(null);
  const [storageLabel, setStorageLabel] = React.useState<'Supabase' | 'Local' | null>(() => {
    if (!value) return null;
    return value.startsWith('data:') ? 'Local' : 'Supabase';
  });
  const [previewOpen, setPreviewOpen] = React.useState(false);

  const handleFile = async (file?: File) => {
    if (!file) return;
    const validationErr = validateImageFile(file);
    if (validationErr) {
      setError(validationErr);
      return;
    }

    setError(null);
    setUploading(true);
    onUploadingChange?.(true);
    try {
      const result = await storageService.uploadReceiptImage(file);
      onChange(result.url);
      setStorageLabel(result.storageType === 'supabase' ? 'Supabase' : 'Local');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không thể tải ảnh hóa đơn.');
    } finally {
      setUploading(false);
      onUploadingChange?.(false);
    }
  };

  return (
    <div className="space-y-2">
      <label className="block text-xs font-bold text-ink">Ảnh hóa đơn bán lẻ (tuỳ chọn)</label>

      <input
        ref={fileInputRef}
        type="file"
        accept="image/png,image/jpeg,image/webp"
        className="hidden"
        disabled={disabled || uploading}
        onChange={(e) => {
          void handleFile(e.target.files?.[0]);
          e.target.value = '';
        }}
      />
      <input
        ref={cameraInputRef}
        type="file"
        accept="image/*"
        capture="environment"
        className="hidden"
        disabled={disabled || uploading}
        onChange={(e) => {
          void handleFile(e.target.files?.[0]);
          e.target.value = '';
        }}
      />

      {uploading ? (
        <div className="flex items-center justify-center gap-2 rounded-xl border border-sand-300 bg-sand-50 p-4 text-xs font-semibold text-muted">
          <Loader2 className="h-4 w-4 animate-spin text-primary-500" />
          <span>Đang tối ưu &amp; tải ảnh hóa đơn...</span>
        </div>
      ) : value ? (
        <div className="flex items-center gap-3 rounded-xl border border-sand-200 bg-sand-50/70 p-2.5">
          <button
            type="button"
            onClick={() => setPreviewOpen(true)}
            className="relative h-14 w-14 shrink-0 cursor-pointer overflow-hidden rounded-lg border border-sand-300 bg-white"
            title="Bấm để xem ảnh hóa đơn"
          >
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img src={value} alt="Ảnh hóa đơn" className="h-full w-full object-cover" />
          </button>
          <div className="min-w-0 flex-1 space-y-1">
            <p className="text-xs font-bold text-ink">Đã đính kèm ảnh hóa đơn</p>
            {storageLabel && (
              <span className="inline-block rounded-md border border-sand-300 bg-white px-2 py-0.5 text-[10px] font-semibold text-muted">
                {storageLabel === 'Supabase' ? 'Supabase Storage' : 'Ảnh nén cục bộ'}
              </span>
            )}
          </div>
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={() => setPreviewOpen(true)}
              className="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-lg border border-sand-300 bg-white text-ink hover:bg-sand-100"
              title="Xem ảnh"
            >
              <Eye className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              disabled={disabled}
              onClick={() => fileInputRef.current?.click()}
              className="inline-flex h-8 cursor-pointer items-center gap-1 rounded-lg border border-sand-300 bg-white px-2.5 text-[11px] font-semibold text-ink hover:bg-sand-100 disabled:opacity-50"
            >
              Đổi
            </button>
            <button
              type="button"
              disabled={disabled}
              onClick={() => {
                onChange('');
                setStorageLabel(null);
              }}
              className="inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-lg border border-danger-200 bg-white text-danger-600 hover:bg-danger-50 disabled:opacity-50"
              title="Xóa ảnh"
            >
              <Trash2 className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
      ) : (
        <div className="grid grid-cols-2 gap-2">
          <button
            type="button"
            disabled={disabled}
            onClick={() => fileInputRef.current?.click()}
            className="inline-flex min-h-11 cursor-pointer items-center justify-center gap-1.5 rounded-xl border border-dashed border-sand-300 bg-sand-50/70 px-3 text-xs font-bold text-ink hover:bg-sand-100 disabled:opacity-50"
          >
            <Upload className="h-4 w-4 text-primary-500" />
            <span>Chọn ảnh</span>
          </button>
          <button
            type="button"
            disabled={disabled}
            onClick={() => cameraInputRef.current?.click()}
            className="inline-flex min-h-11 cursor-pointer items-center justify-center gap-1.5 rounded-xl border border-dashed border-sand-300 bg-sand-50/70 px-3 text-xs font-bold text-ink hover:bg-sand-100 disabled:opacity-50"
          >
            <Camera className="h-4 w-4 text-primary-500" />
            <span>Chụp hóa đơn</span>
          </button>
        </div>
      )}

      {error && <p className="text-xs font-semibold text-danger-600">{error}</p>}

      {previewOpen && value && (
        <ReceiptImageLightbox url={value} onClose={() => setPreviewOpen(false)} />
      )}
    </div>
  );
}

export function ReceiptPreviewButton({
  url,
  label = 'Xem HĐ',
}: {
  url?: string | null;
  label?: string;
}) {
  const [open, setOpen] = React.useState(false);
  if (!url) return null;

  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="inline-flex cursor-pointer items-center gap-1 rounded-md border border-sand-300 bg-white px-2 py-0.5 text-[11px] font-semibold text-primary-600 hover:bg-sand-100"
      >
        <Eye className="h-3 w-3" />
        <span>{label}</span>
      </button>
      {open && <ReceiptImageLightbox url={url} onClose={() => setOpen(false)} />}
    </>
  );
}

function ReceiptImageLightbox({ url, onClose }: { url: string; onClose: () => void }) {
  return (
    <div
      className="fixed inset-0 z-60 flex items-center justify-center bg-stone-900/75 p-4"
      onClick={onClose}
    >
      <div
        className="relative flex max-h-[90vh] max-w-2xl flex-col gap-3 rounded-2xl bg-white p-4 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between border-b border-sand-200 pb-2">
          <h4 className="text-sm font-bold text-ink">Ảnh hóa đơn bán lẻ</h4>
          <button
            type="button"
            onClick={onClose}
            className="flex h-8 w-8 cursor-pointer items-center justify-center rounded-lg border border-sand-300 text-ink hover:bg-sand-100"
            aria-label="Đóng ảnh hóa đơn"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img
          src={url}
          alt="Ảnh hóa đơn bán lẻ"
          className="max-h-[75vh] w-auto rounded-xl object-contain"
        />
      </div>
    </div>
  );
}
