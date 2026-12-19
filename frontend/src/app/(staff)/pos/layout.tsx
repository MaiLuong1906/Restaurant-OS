'use client';

import * as React from 'react';
import StaffLayout from '@/components/staff/StaffLayout';
import { usePosQuickActions } from '@/components/staff/QuickActions';
import { usePosStore } from '@/stores/usePosStore';
import { toast } from '@/stores/useToastStore';

export default function PosLayout({ children }: { children: React.ReactNode }) {
  const posActions = usePosQuickActions();
  const lastActionToast = usePosStore((s) => s.lastActionToast);
  const clearToast = usePosStore((s) => s.clearToast);

  React.useEffect(() => {
    if (!lastActionToast) return;

    const isError = /thất bại|không thể|chưa đồng bộ|lỗi/i.test(lastActionToast);
    const cleanMessage = lastActionToast.replace(/^[\s✅❌⚠️ℹ️•-]+/, '').trim();
    toast.show(cleanMessage || lastActionToast, {
      id: 'pos-toast',
      variant: isError ? 'error' : 'success',
    });
    clearToast();
  }, [lastActionToast, clearToast]);

  return (
    <StaffLayout homeHref="/pos" quickActions={posActions}>
      {children}
    </StaffLayout>
  );
}
