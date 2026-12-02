'use client';

import { useEffect } from 'react';
import { useRouter } from 'next/navigation';
import { useCartStore } from '@/stores/useCartStore';

/**
 * M3: PIN và trạng thái xác thực KHÔNG được persist. Sau F5/reload, nếu store còn tableToken
 * nhưng chưa xác thực lại trong phiên làm việc này thì đưa khách về trang QR để:
 * - Chủ bàn: Backend nhận diện lại qua deviceId (không cần nhập PIN).
 * - Thành viên: bắt buộc nhập lại PIN 4 số.
 */
export function useTableSessionGuard(enabled: boolean) {
  const router = useRouter();
  const tableId = useCartStore((s) => s.tableId);
  const tableToken = useCartStore((s) => s.tableToken);
  const pinVerified = useCartStore((s) => s.pinVerified);

  useEffect(() => {
    if (!enabled || !tableId || !tableToken || pinVerified) return;
    router.replace(`/qr/${tableId}?token=${encodeURIComponent(tableToken)}`);
  }, [enabled, tableId, tableToken, pinVerified, router]);
}
