'use client';

import * as React from 'react';
import { useWaiterStore } from '@/stores/useWaiterStore';
import { WaiterFloorPlan } from '@/components/waiter/WaiterFloorPlan';
import { WaiterSendKitchenModal } from '@/components/waiter/WaiterSendKitchenModal';
import { WaiterTransferModal } from '@/components/waiter/WaiterTransferModal';
import { WaiterToast } from '@/components/waiter/WaiterToast';

export default function WaiterTablesPage() {
  const setActiveTab = useWaiterStore((s) => s.setActiveTab);

  React.useEffect(() => {
    setActiveTab('floor');
  }, [setActiveTab]);

  return (
    <div className="flex min-h-screen flex-col bg-ops-bg text-ink antialiased">
      {/* Main Work Area: Floor Plan */}
      <main className="w-full flex-1 max-w-[1720px] mx-auto px-3.5 sm:px-6 py-4 sm:py-6 pb-28 lg:pb-12">
        <WaiterFloorPlan />
      </main>

      {/* Modals & Overlay Services */}
      <WaiterSendKitchenModal />
      <WaiterTransferModal />
      <WaiterToast />
    </div>
  );
}
