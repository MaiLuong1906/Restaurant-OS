'use client';

import React from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import {
  Calendar,
  FileText,
  DollarSign,
  UserCheck,
  GitMerge,
  Wallet,
  LayoutGrid,
  ClipboardList,
} from 'lucide-react';
import { useQuickActionIntentStore } from '@/stores/useQuickActionIntentStore';

export interface QuickActionItem {
  icon: React.ComponentType<{ className?: string }>;
  label: string;
  sub?: string;
  href?: string;
  onClick?: () => void;
}

export interface QuickActionsProps {
  title: string;
  subtitle?: string;
  actions: QuickActionItem[];
  onItemClick?: () => void;
}

export const CHEF_QUICK_ACTIONS: QuickActionItem[] = [
  {
    icon: Calendar,
    label: 'Lịch ca',
    href: '/staff/schedule',
  },
  {
    icon: FileText,
    label: 'Xin nghỉ',
    href: '/staff/leave',
  },
  {
    icon: DollarSign,
    label: 'Lương & Tip',
    href: '/staff/payslip',
  },
];

export const WAITER_QUICK_ACTIONS: QuickActionItem[] = [
  {
    icon: LayoutGrid,
    label: 'Sơ đồ bàn',
    href: '/wait/tables',
  },
  {
    icon: ClipboardList,
    label: 'Theo dõi món',
    href: '/wait/tracking',
  },
];

export function usePosQuickActions(): QuickActionItem[] {
  const router = useRouter();
  const setPosIntent = useQuickActionIntentStore((s) => s.setPosIntent);
  const setPendingReservationSubTab = useQuickActionIntentStore(
    (s) => s.setPendingReservationSubTab
  );
  const setPendingSplitMerge = useQuickActionIntentStore((s) => s.setPendingSplitMerge);

  return React.useMemo<QuickActionItem[]>(
    () => [
      {
        icon: UserCheck,
        label: 'Check-in khách',
        onClick: () => {
          setPendingReservationSubTab('checkin');
          setPosIntent('checkin');
          router.push('/pos/reservation');
        },
      },
      {
        icon: GitMerge,
        label: 'Tách / Gộp bàn',
        onClick: () => {
          setPendingSplitMerge(true);
          setPosIntent('splitmerge');
          router.push('/pos/floor');
        },
      },
      {
        icon: Wallet,
        label: 'Đối soát ca',
        onClick: () => {
          setPosIntent('settlement');
          router.push('/pos/shift');
        },
      },
    ],
    [router, setPosIntent, setPendingReservationSubTab, setPendingSplitMerge]
  );
}

const itemClassName =
  'min-h-[76px] p-3 px-2 rounded-lg border border-sand-200 bg-white hover:bg-neutral-50 active:scale-98 flex flex-col items-center justify-center gap-1.5 text-center shadow-xs transition-transform cursor-pointer';

export function QuickActions({ title, actions, onItemClick }: QuickActionsProps) {
  return (
    <section className="bg-white border border-sand-200 rounded-2xl p-5 md:p-6 shadow-warm">
      <h2 className="text-lg font-bold text-ink mb-3">{title}</h2>
      <div
        className={`grid grid-cols-2 ${
          actions.length === 2
            ? 'md:grid-cols-2'
            : actions.length === 3
            ? 'md:grid-cols-3'
            : 'md:grid-cols-4'
        } gap-3`}
      >
        {actions.map((action, idx) => {
          const Icon = action.icon;
          const content = (
            <>
              <Icon className="h-5 w-5 text-ops-brand" />
              <span className="text-sm font-semibold text-ink">{action.label}</span>
            </>
          );

          if (action.href) {
            return (
              <Link
                key={action.href || idx}
                href={action.href}
                className={itemClassName}
                onClick={onItemClick}
              >
                {content}
              </Link>
            );
          }

          return (
            <button
              key={action.label || idx}
              type="button"
              onClick={() => {
                action.onClick?.();
                onItemClick?.();
              }}
              className={itemClassName}
            >
              {content}
            </button>
          );
        })}
      </div>
    </section>
  );
}
