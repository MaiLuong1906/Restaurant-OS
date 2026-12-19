'use client';

import * as React from 'react';
import { useRouter } from 'next/navigation';

/**
 * Màn hình Xin nghỉ đã được ẩn trên giao diện Frontend.
 * Tự động điều hướng về màn hình Lịch ca & Đăng ký ca (/staff/schedule).
 */
export default function LeavePage() {
  const router = useRouter();

  React.useEffect(() => {
    router.replace('/staff/schedule');
  }, [router]);

  return null;
}
