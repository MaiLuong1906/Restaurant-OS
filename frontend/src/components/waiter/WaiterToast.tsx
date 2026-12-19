'use client';

import * as React from 'react';
import { useWaiterStore } from '@/stores/useWaiterStore';
import { toast } from '@/stores/useToastStore';

/**
 * Bridge đồng bộ toast của Waiter sang GlobalToaster.
 */
export function WaiterToast() {
  const toastMessage = useWaiterStore((s) => s.toastMessage);
  const clearToast = useWaiterStore((s) => s.clearToast);

  React.useEffect(() => {
    if (!toastMessage) return;

    const isError =
      toastMessage.includes('🚨') || /lỗi|thất bại|không thể/i.test(toastMessage);
    const isWarning =
      !isError &&
      (toastMessage.includes('⚠️') ||
        toastMessage.includes('⚡') ||
        toastMessage.includes('💳') ||
        toastMessage.includes('🔔'));

    const cleanMessage = toastMessage.replace(/^[\s✅❌🚨⚠️⚡💳🔔•-]+/, '').trim();
    toast.show(cleanMessage || toastMessage, {
      id: 'waiter-toast',
      variant: isError ? 'error' : isWarning ? 'warning' : 'success',
    });
    clearToast();
  }, [toastMessage, clearToast]);

  return null;
}
