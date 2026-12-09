'use client';

import * as React from 'react';
import { toast, ToastVariant } from '@/stores/useToastStore';

export type ToastType = ToastVariant;

export interface AdminToastProps {
  message: string | null;
  type?: ToastType;
  onClose?: () => void;
}

function inferToastVariant(message: string, explicitType?: ToastType): ToastType {
  if (explicitType) return explicitType;
  if (message.includes('❌') || /lỗi|thất bại|không thể|từ chối/i.test(message)) return 'error';
  if (message.includes('⏸') || message.includes('🗑') || /tạm dừng|tạm hết|hết món|xóa/i.test(message)) {
    return 'warning';
  }
  if (message.includes('✅') || /thành công|đã cập nhật|đã tạo|mở bán/i.test(message)) return 'success';
  return 'info';
}

function cleanToastText(message: string): string {
  return message.replace(/^[\s✅❌⏸🗑⚠️ℹ️•-]+/, '').trim();
}

/**
 * Bridge giữ tương thích ngược cho các trang Admin đang dùng <AdminToast />.
 * Thực tế hiển thị tập trung qua <GlobalToaster /> ở RootLayout.
 */
export function AdminToast({ message, type, onClose }: AdminToastProps) {
  React.useEffect(() => {
    if (!message) return;
    toast.show(cleanToastText(message), {
      id: 'admin-toast',
      variant: inferToastVariant(message, type),
    });
    onClose?.();
  }, [message, type, onClose]);

  return null;
}

/**
 * Hook tương thích ngược — đẩy trực tiếp thông báo lên GlobalToaster.
 */
export function useAdminToast(duration = 3500) {
  const showToast = React.useCallback(
    (msg: string, explicitType?: ToastType) => {
      toast.show(cleanToastText(msg), {
        id: 'admin-toast',
        variant: inferToastVariant(msg, explicitType),
        duration,
      });
    },
    [duration],
  );

  const hideToast = React.useCallback(() => {
    toast.dismiss('admin-toast');
  }, []);

  return { toastMsg: null as string | null, showToast, hideToast };
}
