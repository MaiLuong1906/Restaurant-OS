'use client';

import * as React from 'react';
import StaffLayout from '@/components/staff/StaffLayout';
import { useAuthStore } from '@/stores/useAuthStore';
import {
  CHEF_QUICK_ACTIONS,
  WAITER_QUICK_ACTIONS,
  usePosQuickActions,
} from '@/components/staff/QuickActions';

export default function StaffSegmentLayout({ children }: { children: React.ReactNode }) {
  const staffUser = useAuthStore((s) => s.staffUser);
  const posActions = usePosQuickActions();

  const role = staffUser?.role?.toUpperCase();

  const quickActions =
    role === 'WAITER'
      ? WAITER_QUICK_ACTIONS
      : role === 'CASHIER'
      ? posActions
      : role === 'CHEF'
      ? CHEF_QUICK_ACTIONS
      : undefined;

  const homeHref =
    role === 'WAITER'
      ? '/wait'
      : role === 'CASHIER'
      ? '/pos'
      : role === 'CHEF'
      ? '/chef'
      : '/staff';

  return (
    <StaffLayout homeHref={homeHref} quickActions={quickActions}>
      {children}
    </StaffLayout>
  );
}
