'use client';

import { Suspense, useEffect, useState, useRef } from 'react';
import { useRouter, useParams, useSearchParams } from 'next/navigation';
import { useCartStore } from '@/stores/useCartStore';
import { customerMenuService, TableInfoDto } from '@/services/customerMenuService';
import { TablePinModal } from '@/components/customer/TablePinModal';
import {
  QrCode,
  ArrowRight,
  Utensils,
  Sparkles,
  AlertCircle,
  Users,
  Loader2,
  RefreshCw,
  KeyRound,
} from 'lucide-react';

function TableQrEntryContent() {
  const params = useParams();
  const searchParams = useSearchParams();

  const rawTableId = params?.tableId;
  const tableId = Array.isArray(rawTableId) ? rawTableId[0] : (rawTableId ?? '');
  const token = searchParams.get('token') ?? undefined;

  const router = useRouter();
  const setTable = useCartStore((state) => state.setTable);
  const setTableSession = useCartStore((state) => state.setTableSession);
  const setActorName = useCartStore((state) => state.setActorName);
  const syncOrder = useCartStore((state) => state.syncOrder);
  const deviceId = useCartStore((state) => state.deviceId);
  const savedActorName = useCartStore((state) => state.actorName);

  const [tableInfo, setTableInfo] = useState<TableInfoDto | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [requiresPinModal, setRequiresPinModal] = useState(false);
  const [pinLockoutSeconds, setPinLockoutSeconds] = useState(0);
  const [hostPin, setHostPin] = useState<string | null>(null);
  const [hostDisplayName, setHostDisplayName] = useState(
    savedActorName && savedActorName !== 'Chủ bàn' && savedActorName !== 'Khách'
      ? savedActorName
      : ''
  );

  // 3D Tilt calculation strictly limited to ±8 degrees (Performance Budget: Rule 04)
  const cardRef = useRef<HTMLDivElement>(null);
  const [tiltStyle, setTiltStyle] = useState({
    transform: 'perspective(1000px) rotateX(0deg) rotateY(0deg)',
    transition: 'transform 0.2s ease-out',
  });

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!cardRef.current) return;
    const rect = cardRef.current.getBoundingClientRect();
    const x = e.clientX - rect.left;
    const y = e.clientY - rect.top;
    const centerX = rect.width / 2;
    const centerY = rect.height / 2;

    // Max tilt ±8 deg
    const rotateY = Math.max(-8, Math.min(8, ((x - centerX) / centerX) * 8));
    const rotateX = Math.max(-8, Math.min(8, -((y - centerY) / centerY) * 8));

    setTiltStyle({
      transform: `perspective(1000px) rotateX(${rotateX.toFixed(1)}deg) rotateY(${rotateY.toFixed(1)}deg)`,
      transition: 'transform 0.05s ease-out',
    });
  };

  const handlePointerLeave = () => {
    setTiltStyle({
      transform: 'perspective(1000px) rotateX(0deg) rotateY(0deg)',
      transition: 'transform 0.4s ease-out',
    });
  };

  useEffect(() => {
    let isMounted = true;
    async function loadTable() {
      setLoading(true);
      setError(null);
      try {
        const info = await customerMenuService.getTableInfo(tableId);
        if (isMounted) {
          const status = info.status ? info.status.toUpperCase() : 'VACANT';
          if (status === 'VACANT') {
            setTable(info.id, info.tableNumber, null, null);
            setTableSession({ isHost: false, sessionPin: null, pinVerified: false });
            setError('Bàn chưa được mở. Quý khách vui lòng liên hệ nhân viên phục vụ để mở bàn.');
            return;
          }
          if (status === 'CLEANING') {
            setError('Bàn này đang được nhân viên dọn dẹp và chuẩn bị. Quý khách vui lòng đợi giây lát hoặc liên hệ nhân viên phục vụ.');
            return;
          }
          if (status === 'RESERVED') {
            setError('Bàn này đã được khách hàng khác đặt trước. Quý khách vui lòng liên hệ nhân viên phục vụ để được sắp xếp bàn mới.');
            return;
          }
          if (status === 'BILLING') {
            setError('Bàn này đang trong quá trình thanh toán. Quý khách vui lòng liên hệ nhân viên phục vụ.');
            return;
          }

          // AC-01 & AC-02: Kiểm tra trạng thái phiên bàn trước khi cấp token vào giỏ nhóm
          if (token) {
            const currentStore = useCartStore.getState();
            // Chỉ tin trạng thái xác thực trong bộ nhớ của phiên làm việc hiện tại (không persist qua F5)
            const alreadyVerifiedThisTable =
              currentStore.pinVerified &&
              currentStore.tableId === info.id &&
              currentStore.tableToken === token;

            let canJoinTable = true;
            try {
              const sessionStatus = await customerMenuService.getTableSessionStatus(
                info.id,
                deviceId,
                token
              );
              if (isMounted && sessionStatus) {
                if (sessionStatus.isHost) {
                  setTable(info.id, info.tableNumber, token, info.currentOrderId || null);
                  setHostPin(sessionStatus.sessionPin ?? null);
                  setPinLockoutSeconds(0);
                  setTableSession({
                    isHost: true,
                    sessionPin: sessionStatus.sessionPin ?? null,
                    pinVerified: true,
                  });
                } else if (sessionStatus.requiresPin) {
                  if (alreadyVerifiedThisTable) {
                    setTable(info.id, info.tableNumber, token, info.currentOrderId || null);
                    setTableSession({
                      isHost: false,
                      sessionPin: null,
                      pinVerified: true,
                    });
                  } else {
                    canJoinTable = false;
                    // Chưa xác thực PIN: giữ tableToken = null trong store để không thể bypass khi bấm "Chỉ xem thực đơn"
                    setTable(info.id, info.tableNumber, null, null);
                    setPinLockoutSeconds(sessionStatus.lockoutSecondsLeft ?? 0);
                    setTableSession({
                      isHost: false,
                      sessionPin: null,
                      pinVerified: false,
                    });
                    setRequiresPinModal(true);
                  }
                } else {
                  setTable(info.id, info.tableNumber, token, info.currentOrderId || null);
                }
              }
            } catch (err: unknown) {
              // Fail-closed: không xác định được phiên bàn thì KHÔNG cấp token, hiện lỗi + nút Thử lại
              if (isMounted) {
                canJoinTable = false;
                setTable(info.id, info.tableNumber, null, null);
                setTableSession({ isHost: false, sessionPin: null, pinVerified: false });
                const backendMsg = err instanceof Error && err.message ? err.message : null;
                setError(
                  backendMsg ||
                    'Không thể xác thực phiên bàn lúc này. Quý khách vui lòng bấm Thử Lại hoặc liên hệ nhân viên phục vụ.'
                );
              }
            }

            if (canJoinTable && info.currentOrderId) {
              try {
                const orderDetails = await customerMenuService.getOrderDetails(info.currentOrderId);
                if (isMounted && orderDetails) {
                  syncOrder(orderDetails);
                }
              } catch {
                // Tiếp tục luồng vào menu bình thường nếu chưa tải được chi tiết đơn cũ
              }
            }
          } else {
            setTable(info.id, info.tableNumber, null, null);
          }

          setTableInfo(info);
        }
      } catch (err: unknown) {
        if (isMounted) {
          const apiErr = err as { status?: number; message?: string };
          if (apiErr.status === 400) {
            setError('Mã QR bàn không đúng định dạng. Quý khách vui lòng quét lại mã QR tại bàn.');
          } else if (apiErr.status === 404) {
            setError('Bàn không khả dụng hoặc đã bị thay đổi mã QR. Vui lòng liên hệ nhân viên phục vụ để được hỗ trợ.');
          } else {
            setError('Không thể kết nối máy chủ nhà hàng. Vui lòng thử lại.');
          }
        }
      } finally {
        if (isMounted) {
          setLoading(false);
        }
      }
    }

    loadTable();
    return () => {
      isMounted = false;
    };
  }, [tableId, token, deviceId, setTable, setTableSession, syncOrder]);

  const enterMenuAsHost = () => {
    // NEW-FE-MF-2b: Chỉ ghi đè tên Chủ bàn khi đúng là Host đang hiển thị mã mời (hostPin != null)
    if (hostPin) {
      setActorName(hostDisplayName.trim() || 'Chủ bàn');
    }
    router.push('/order');
  };

  return (
    <div className="min-h-screen bg-[#fff8f6] text-[#1e1b1a] flex flex-col items-center justify-center p-6 text-center select-none">
      <div
        ref={cardRef}
        onPointerMove={handlePointerMove}
        onPointerLeave={handlePointerLeave}
        style={{
          transform: tiltStyle.transform,
          transition: tiltStyle.transition,
          willChange: 'transform',
        }}
        className="mx-auto w-full max-w-sm rounded-3xl bg-white p-7 shadow-[0_12px_40px_rgba(154,64,28,0.12)] border border-[#dcc1b8]/50 flex flex-col items-center gpu-accelerated"
      >
        {/* Top QR Icon Badge */}
        <div className="relative mb-5">
          <div className="h-20 w-20 rounded-3xl bg-gradient-to-tr from-[#9a401c] to-[#ba5831] flex items-center justify-center shadow-lg shadow-[#9a401c]/30">
            <QrCode className="h-10 w-10 text-white" />
          </div>
          <span className="absolute -bottom-1 -right-1 flex h-7 w-7 items-center justify-center rounded-full bg-[#00873a] text-white shadow-sm ring-2 ring-white">
            <Sparkles className="h-3.5 w-3.5" />
          </span>
        </div>

        {/* State 1: Loading */}
        {loading && (
          <div className="flex flex-col items-center py-4 space-y-3">
            <Loader2 className="h-7 w-7 animate-spin text-[#9a401c]" />
            <p className="text-xs font-semibold text-[#56423c]">
              Đang xác thực mã QR bàn ăn...
            </p>
          </div>
        )}

        {/* State 2: Error 404 / Bàn không tồn tại */}
        {!loading && error && (
          <div className="flex flex-col items-center py-2 space-y-3 w-full">
            <div className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-rose-100 text-xs font-bold text-rose-800">
              <AlertCircle className="h-3.5 w-3.5 text-rose-600" />
              <span>Lỗi bàn ăn</span>
            </div>
            <h1 className="font-display text-xl font-bold tracking-tight text-[#1e1b1a]">
              Bàn Không Khả Dụng
            </h1>
            <p className="text-xs text-[#56423c] leading-relaxed">
              {error}
            </p>
            <div className="pt-2 w-full flex flex-col gap-2">
              <button
                type="button"
                onClick={() => router.push('/order')}
                className="w-full min-h-[44px] py-2.5 px-4 rounded-full bg-[#9a401c] text-white font-bold text-xs shadow-md flex items-center justify-center gap-2 active:scale-95 transition-transform"
              >
                <span>Xem Thực Đơn Chung</span>
                <ArrowRight className="h-4 w-4" />
              </button>
              <button
                type="button"
                onClick={() => window.location.reload()}
                className="w-full min-h-[40px] py-2 px-4 rounded-full border border-[#dcc1b8] text-xs font-semibold text-[#56423c] flex items-center justify-center gap-1.5 hover:bg-[#f5ecea]"
              >
                <RefreshCw className="h-3.5 w-3.5" />
                <span>Thử Lại</span>
              </button>
            </div>
          </div>
        )}

        {/* State 3: Normal / Success */}
        {!loading && !error && tableInfo && (
          <>
            <div className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-[#ffdbcf] text-xs font-bold text-[#380d00] mb-3">
              <Utensils className="h-3.5 w-3.5 text-[#9a401c]" />
              <span>Phố Cổ Dine • Đã kết nối</span>
            </div>

            <h1 className="font-display text-2xl font-bold tracking-tight text-[#1e1b1a] mb-1">
              Chào mừng đến với{' '}
              <span className="text-[#9a401c]">{tableInfo.tableNumber}</span>
            </h1>

            <div className="flex items-center gap-2 text-xs font-semibold text-[#56423c] mb-4">
              <span className="flex items-center gap-1">
                <Users className="h-3 w-3" />
                <span>Sức chứa: {tableInfo.capacity} khách</span>
              </span>
              <span>•</span>
              <span className="text-[#00873a] font-bold">Trực tiếp tại bàn</span>
            </div>

            {hostPin && (
              <div className="mb-4 w-full rounded-2xl bg-amber-50 border border-amber-300/80 px-4 py-3 text-center space-y-2.5">
                <div>
                  <p className="flex items-center justify-center gap-1.5 text-[11px] font-bold uppercase tracking-wider text-amber-800">
                    <KeyRound className="h-3.5 w-3.5 text-amber-600" />
                    <span>Bạn là Chủ Bàn · Mã mời nhóm</span>
                  </p>
                  <p className="ops-nums mt-1 font-display text-2xl font-extrabold tracking-[0.25em] text-[#9a401c]">
                    {hostPin}
                  </p>
                  <p className="mt-0.5 text-[11px] text-amber-700">
                    Chia sẻ 4 số này để bạn bè cùng bàn tham gia giỏ hàng nhóm
                  </p>
                </div>

                {/* Thu thập tên Chủ bàn tùy chọn để minh bạch giỏ hàng nhóm */}
                <div className="pt-1 text-left">
                  <label
                    htmlFor="host-display-name"
                    className="block text-[11px] font-semibold text-amber-900 mb-1"
                  >
                    Tên của bạn trên giỏ nhóm (tùy chọn)
                  </label>
                  <input
                    id="host-display-name"
                    type="text"
                    maxLength={30}
                    value={hostDisplayName}
                    onChange={(e) => setHostDisplayName(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') {
                        e.preventDefault();
                        enterMenuAsHost();
                      }
                    }}
                    placeholder="VD: Anh Lượng, Minh..."
                    className="w-full min-h-[40px] rounded-xl border border-amber-300 bg-white px-3 text-xs text-[#1e1b1a] placeholder:text-[#89726a] focus:border-[#9a401c] focus:outline-none"
                  />
                </div>
              </div>
            )}

            <p className="text-xs text-[#56423c] leading-relaxed mb-5">
              Quý khách vui lòng chọn món ăn trên thực đơn điện tử Phố Cổ. Đơn gọi
              món sẽ được chuyển thẳng tới Bếp &amp; Quầy bar ngay tức thì.
            </p>

            <button
              type="button"
              onClick={enterMenuAsHost}
              className="w-full min-h-[48px] py-3.5 px-6 rounded-full bg-[#9a401c] hover:bg-[#ba5831] text-white font-bold text-sm shadow-md flex items-center justify-center gap-2 transition-transform active:scale-95"
            >
              <span>Khám Phá Thực Đơn Ngay</span>
              <ArrowRight className="h-4 w-4" />
            </button>

            <p className="mt-3 text-xs font-medium text-[#56423c]">
              Đặc sản hôm nay: Bún chả than hoa • Chả cá Lã Vọng • Lẩu riêu cua
            </p>
          </>
        )}
      </div>

      {tableInfo && (
        <TablePinModal
          isOpen={requiresPinModal}
          tableId={tableInfo.id}
          tableNumber={tableInfo.tableNumber}
          deviceId={deviceId}
          tableToken={token}
          initialLockoutSeconds={pinLockoutSeconds}
          onSuccess={({ sessionToken, customerName }) => {
            setTable(tableInfo.id, tableInfo.tableNumber, sessionToken, tableInfo.currentOrderId || null);
            setTableSession({
              isHost: false,
              sessionPin: null,
              pinVerified: true,
              actorName: customerName,
            });
            setRequiresPinModal(false);
            router.push('/order');
          }}
          onCancel={() => {
            setRequiresPinModal(false);
            router.push('/order');
          }}
        />
      )}
    </div>
  );
}

export default function TableQrEntryPage() {
  return (
    <Suspense
      fallback={
        <div className="min-h-screen bg-[#fff8f6] text-[#1e1b1a] flex flex-col items-center justify-center p-4">
          <Loader2 className="h-8 w-8 animate-spin text-[#9a401c] mb-2" />
          <p className="text-xs font-semibold text-[#56423c]">Đang nhận diện bàn ăn...</p>
        </div>
      }
    >
      <TableQrEntryContent />
    </Suspense>
  );
}
