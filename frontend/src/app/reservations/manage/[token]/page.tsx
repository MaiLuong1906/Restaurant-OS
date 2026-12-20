'use client';

import { useCallback, useEffect, useState } from 'react';
import { useParams } from 'next/navigation';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL || 'http://localhost:8080/api/v1';

interface PublicReservation {
  shortCode: string | null;
  maskedCustomerName: string | null;
  maskedCustomerPhone: string | null;
  maskedCustomerEmail: string | null;
  tableNumber: string | null;
  zoneName: string | null;
  guestCount: number;
  reservationTime: string;
  status: string;
  manageTokenExpiresAt: string | null;
}

const STATUS_LABELS: Record<string, string> = {
  PENDING: 'Đang chờ xác nhận',
  CONFIRMED: 'Đã xác nhận',
  SEATED: 'Đã nhận bàn',
  CANCELLED: 'Đã hủy',
  NO_SHOW: 'Khách không đến',
};

function formatDateTime(iso: string): string {
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  }).format(new Date(iso));
}

export default function ManageReservationPage() {
  const params = useParams<{ token: string }>();
  const token = params?.token ?? '';
  const [reservation, setReservation] = useState<PublicReservation | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [confirmingCancel, setConfirmingCancel] = useState(false);
  const [newTime, setNewTime] = useState('');
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await fetch(`${API_BASE_URL}/reservations/manage/${encodeURIComponent(token)}`);
      const payload = await res.json().catch(() => null);
      if (!res.ok || !payload?.success) {
        throw new Error(payload?.message || 'Link quản lý đặt bàn không hợp lệ hoặc đã hết hạn.');
      }
      setReservation(payload.data as PublicReservation);
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không tải được thông tin đặt bàn.');
    } finally {
      setLoading(false);
    }
  }, [token]);

  useEffect(() => {
    if (token) void load();
    const action = new URLSearchParams(window.location.search).get('action');
    if (action === 'cancel') setConfirmingCancel(true);
  }, [token, load]);

  const cancel = async () => {
    setBusy(true);
    setNotice(null);
    try {
      const res = await fetch(`${API_BASE_URL}/reservations/manage/${encodeURIComponent(token)}/cancel`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ reason: 'Khách hủy qua link email' }),
      });
      const payload = await res.json().catch(() => null);
      if (!res.ok || !payload?.success) {
        throw new Error(payload?.message || 'Không hủy được đơn đặt bàn.');
      }
      setReservation(payload.data as PublicReservation);
      setConfirmingCancel(false);
      setNotice('Đã hủy đơn đặt bàn. Hẹn gặp quý khách lần sau tại Phố Cổ!');
    } catch (err) {
      setNotice(err instanceof Error ? err.message : 'Không hủy được đơn đặt bàn.');
    } finally {
      setBusy(false);
    }
  };

  const reschedule = async () => {
    if (!newTime) {
      setNotice('Vui lòng chọn thời gian mới.');
      return;
    }
    setBusy(true);
    setNotice(null);
    try {
      const res = await fetch(`${API_BASE_URL}/reservations/manage/${encodeURIComponent(token)}/reschedule`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ newReservationTime: new Date(newTime).toISOString() }),
      });
      const payload = await res.json().catch(() => null);
      if (!res.ok || !payload?.success) {
        throw new Error(payload?.message || 'Không đổi được giờ đặt bàn.');
      }
      setReservation(payload.data as PublicReservation);
      setNotice('Đã đổi giờ đặt bàn thành công. Email xác nhận mới sẽ được gửi tới quý khách.');
    } catch (err) {
      setNotice(err instanceof Error ? err.message : 'Không đổi được giờ đặt bàn.');
    } finally {
      setBusy(false);
    }
  };

  const isActive = reservation && (reservation.status === 'CONFIRMED' || reservation.status === 'PENDING');

  return (
    <main style={{ minHeight: '100vh', background: '#FBF6EE', padding: '32px 16px', fontFamily: 'system-ui, sans-serif' }}>
      <section
        style={{
          maxWidth: 520, margin: '0 auto', background: '#FFFFFF', borderRadius: 16,
          border: '1px solid #EAD9C2', padding: 28, color: '#2B2118',
          boxShadow: '0 12px 32px rgba(91, 35, 51, 0.12)',
        }}
      >
        <h1 style={{ margin: '0 0 4px', fontSize: 24, color: '#5B2333' }}>Phố Cổ — Quản lý đặt bàn</h1>
        {loading && <p>Đang tải thông tin đặt bàn…</p>}
        {!loading && error && (
          <div>
            <p style={{ color: '#B3261E' }}>{error}</p>
            <p>Vui lòng kiểm tra lại liên kết trong email hoặc liên hệ nhà hàng để được hỗ trợ.</p>
          </div>
        )}
        {!loading && reservation && (
          <div>
            <dl style={{ display: 'grid', gridTemplateColumns: 'auto 1fr', gap: '8px 16px', margin: '16px 0' }}>
              <dt>Mã đặt bàn</dt><dd style={{ margin: 0, fontWeight: 700 }}>{reservation.shortCode ?? '—'}</dd>
              <dt>Khách</dt><dd style={{ margin: 0 }}>{reservation.maskedCustomerName ?? '—'} · {reservation.maskedCustomerPhone ?? ''}</dd>
              <dt>Thời gian</dt><dd style={{ margin: 0 }}>{formatDateTime(reservation.reservationTime)}</dd>
              <dt>Bàn</dt><dd style={{ margin: 0 }}>{reservation.tableNumber ?? 'Nhà hàng sẽ sắp xếp'}{reservation.zoneName ? ` · ${reservation.zoneName}` : ''}</dd>
              <dt>Số khách</dt><dd style={{ margin: 0 }}>{reservation.guestCount}</dd>
              <dt>Trạng thái</dt><dd style={{ margin: 0, fontWeight: 700 }}>{STATUS_LABELS[reservation.status] ?? reservation.status}</dd>
            </dl>

            {notice && <p style={{ background: '#FBF6EE', border: '1px solid #EAD9C2', borderRadius: 8, padding: 12 }}>{notice}</p>}

            {isActive && (
              <div style={{ display: 'grid', gap: 20, marginTop: 8 }}>
                <div>
                  <label htmlFor="new-time" style={{ display: 'block', fontWeight: 600, marginBottom: 8 }}>
                    Đổi giờ đặt bàn
                  </label>
                  <input
                    id="new-time"
                    type="datetime-local"
                    value={newTime}
                    onChange={(e) => setNewTime(e.target.value)}
                    style={{ width: '100%', padding: 10, borderRadius: 8, border: '1px solid #CBB79B', boxSizing: 'border-box' }}
                  />
                  <button
                    type="button"
                    onClick={reschedule}
                    disabled={busy}
                    style={{
                      marginTop: 10, width: '100%', padding: '12px 16px', borderRadius: 10, border: 'none',
                      background: '#5B2333', color: '#FFFFFF', fontWeight: 700, cursor: busy ? 'wait' : 'pointer',
                    }}
                  >
                    Xác nhận đổi giờ
                  </button>
                </div>

                <div style={{ borderTop: '1px solid #EAD9C2', paddingTop: 16 }}>
                  {!confirmingCancel ? (
                    <button
                      type="button"
                      onClick={() => setConfirmingCancel(true)}
                      disabled={busy}
                      style={{
                        width: '100%', padding: '12px 16px', borderRadius: 10,
                        border: '1px solid #B3261E', background: '#FFFFFF', color: '#B3261E',
                        fontWeight: 700, cursor: 'pointer',
                      }}
                    >
                      Hủy đặt bàn
                    </button>
                  ) : (
                    <div>
                      <p style={{ fontWeight: 600 }}>Quý khách chắc chắn muốn hủy đơn đặt bàn này?</p>
                      <p>Mở liên kết trong email chưa hủy đặt bàn. Đơn chỉ bị hủy khi quý khách bấm nút Xác nhận hủy bên dưới.</p>
                      <div style={{ display: 'flex', gap: 10 }}>
                        <button
                          type="button"
                          onClick={cancel}
                          disabled={busy}
                          style={{
                            flex: 1, padding: '12px 16px', borderRadius: 10, border: 'none',
                            background: '#B3261E', color: '#FFFFFF', fontWeight: 700,
                            cursor: busy ? 'wait' : 'pointer',
                          }}
                        >
                          {busy ? 'Đang hủy…' : 'Xác nhận hủy'}
                        </button>
                        <button
                          type="button"
                          onClick={() => setConfirmingCancel(false)}
                          disabled={busy}
                          style={{
                            flex: 1, padding: '12px 16px', borderRadius: 10,
                            border: '1px solid #CBB79B', background: '#FFFFFF', color: '#2B2118',
                            fontWeight: 700, cursor: 'pointer',
                          }}
                        >
                          Giữ lại đơn
                        </button>
                      </div>
                    </div>
                  )}
                </div>
              </div>
            )}
            {reservation.status === 'CANCELLED' && !notice && (
              <p>Đơn đặt bàn này đã được hủy. Liên kết này không còn thao tác được nữa.</p>
            )}
          </div>
        )}
      </section>
    </main>
  );
}
