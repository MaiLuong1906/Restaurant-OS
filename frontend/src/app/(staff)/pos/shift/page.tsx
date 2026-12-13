'use client';

import * as React from 'react';
import { usePosStore } from '@/stores/usePosStore';
import { ShiftSettlementView } from '@/components/pos/ShiftSettlementModal';

export default function PosShiftPage() {
  const {
    backendShift,
    shiftHistory,
    preCloseCheck,
    shiftLoading,
    shiftInitialized,
    shiftError,
    syncRealtimeClockSeed,
    initializeWebSocket,
    fetchCurrentShift,
    fetchShiftHistory,
    fetchPreCloseCheck,
    openCashShift,
    recordCashPayout,
    reconcileCashPayout,
    recordCashDrawerEvent,
    settleCashShift,
  } = usePosStore();

  React.useEffect(() => {
    syncRealtimeClockSeed();
    initializeWebSocket();
    void fetchCurrentShift();
    void fetchShiftHistory();
  }, [syncRealtimeClockSeed, initializeWebSocket, fetchCurrentShift, fetchShiftHistory]);

  React.useEffect(() => {
    if (backendShift?.status === 'OPEN') {
      void fetchPreCloseCheck();
    }
  }, [backendShift?.id, backendShift?.status, fetchPreCloseCheck]);

  return (
    <div className="min-h-screen bg-ops-bg font-sans text-ink">
      <ShiftSettlementView
        shift={backendShift}
        history={shiftHistory}
        preCloseCheck={preCloseCheck}
        loading={shiftLoading}
        initialized={shiftInitialized}
        error={shiftError}
        onRefresh={() => {
          void fetchCurrentShift();
          void fetchShiftHistory();
        }}
        onRefreshPreCloseCheck={() => {
          void fetchPreCloseCheck();
        }}
        onOpenShift={openCashShift}
        onRecordPayout={recordCashPayout}
        onReconcilePayout={reconcileCashPayout}
        onRecordDrawerEvent={recordCashDrawerEvent}
        onSettleShift={settleCashShift}
      />
    </div>
  );
}
