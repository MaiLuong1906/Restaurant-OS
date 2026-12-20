'use client';

import { useCallback, useEffect, useMemo, useState } from 'react';
import { useParams } from 'next/navigation';
import Link from 'next/link';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL || 'http://localhost:8080/api/v1';
const HOTLINE = '0979880454';
const ADDRESS = '12 Hàng Bè, Hoàn Kiếm, Hà Nội';
const MAPS_URL =
  'https://www.google.com/maps/search/?api=1&query=12+H%C3%A0ng+B%C3%A8%2C+Ho%C3%A0n+Ki%E1%BA%BFm%2C+H%C3%A0+N%E1%BB%99i';
const DAY_CHOICES = 14;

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

interface ManageTimeSlot {
  time: string;
  reservationTime: string;
  available: boolean;
}

type View = 'choose' | 'reschedule' | 'cancel' | 'rescheduled' | 'cancelled';

const STATUS_LABELS: Record<string, string> = {
  PENDING: 'Đang chờ xác nhận',
  CONFIRMED: 'Đã xác nhận',
  SEATED: 'Đã nhận bàn',
  CANCELLED: 'Đã hủy',
  NO_SHOW: 'Khách không đến',
};

/** "Thứ Sáu, 18:00 26/12/2026" — Vietnamese weekday, 24h clock. */
function formatDateTime(iso: string): string {
  const parts = new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    weekday: 'long',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  }).formatToParts(new Date(iso));
  const get = (type: string) => parts.find((p) => p.type === type)?.value ?? '';
  const weekday = get('weekday');
  const label = weekday.charAt(0).toUpperCase() + weekday.slice(1);
  return `${label}, ${get('hour')}:${get('minute')} ${get('day')}/${get('month')}/${get('year')}`;
}

/** Calendar date (yyyy-mm-dd) in restaurant time, offset by whole days. */
function restaurantDate(offsetDays: number): string {
  const base = new Date(Date.now() + offsetDays * 24 * 60 * 60 * 1000);
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Ho_Chi_Minh',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(base);
}

/** "Thứ Sáu, 26/12/2026" label for a yyyy-mm-dd date. */
function formatDateLabel(date: string): string {
  const noon = new Date(`${date}T12:00:00+07:00`);
  const weekday = new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    weekday: 'long',
  }).format(noon);
  const [year, month, day] = date.split('-');
  return `${weekday.charAt(0).toUpperCase() + weekday.slice(1)}, ${day}/${month}/${year}`;
}

const primaryButton: React.CSSProperties = {
  width: '100%', padding: '12px 16px', borderRadius: 10, border: 'none',
  background: '#8C1D2C', color: '#FFFFFF', fontWeight: 700, fontSize: 15,
};

export default function ManageReservationPage() {
  const params = useParams<{ token: string }>();
  const token = params?.token ?? '';
  const [reservation, setReservation] = useState<PublicReservation | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [view, setView] = useState<View>('choose');
  const [notice, setNotice] = useState<string | null>(null);
  const [cancelReason, setCancelReason] = useState('');
  const [selectedDate, setSelectedDate] = useState<string>('');
  const [slots, setSlots] = useState<ManageTimeSlot[]>([]);
  const [slotsLoading, setSlotsLoading] = useState(false);
  const [selectedSlot, setSelectedSlot] = useState<string | null>(null);

  const dateChoices = useMemo(
    () => Array.from({ length: DAY_CHOICES }, (_, i) => restaurantDate(i)),
    [],
  );

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const res = await fetch(`${API_BASE_URL}/reservations/manage/${encodeURIComponent(token)}`);
      const payload = await res.json().catch(() => null);
      if (!res.ok || !payload?.success) {
        throw new Error(payload?.message || 'Link quản lý đặt bàn không hợp lệ hoặc đã hết hạn.');
      }
      const data = payload.data as PublicReservation;
      setReservation(data);
      setError(null);
      if (data.status === 'CANCELLED') setView('cancelled');
      const reservationDate = new Intl.DateTimeFormat('en-CA', {
        timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit',
      }).format(new Date(data.reservationTime));
      setSelectedDate((current) => current || (reservationDate >= restaurantDate(0) ? reservationDate : restaurantDate(0)));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không tải được thông tin đặt bàn.');
    } finally {
      setLoading(false);
    }
  }, [token]);

  useEffect(() => {
    const action = new URLSearchParams(window.location.search).get('action');
    if (action === 'cancel') setView('cancel');
    else if (action === 'reschedule') setView('reschedule');
    if (token) void load();
  }, [token, load]);

  const loadSlots = useCallback(async (date: string) => {
    if (!date) return;
    setSlotsLoading(true);
    setSelectedSlot(null);
    try {
      const res = await fetch(
        `${API_BASE_URL}/reservations/manage/${encodeURIComponent(token)}/slots?date=${date}`,
      );
      const payload = await res.json().catch(() => null);
      if (!res.ok || !payload?.success) {
        throw new Error(payload?.message || 'Không tải được khung giờ trống.');
      }
      setSlots(payload.data as ManageTimeSlot[]);
    } catch (err) {
      setSlots([]);
      setNotice(err instanceof Error ? err.message : 'Không tải được khung giờ trống.');
    } finally {
      setSlotsLoading(false);
    }
  }, [token]);

  useEffect(() => {
    if (view === 'reschedule' && selectedDate && reservation) {
      void loadSlots(selectedDate);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [view, selectedDate, reservation?.shortCode]);

  const cancel = async () => {
    setBusy(true);
    setNotice(null);
    try {
      const reason = cancelReason.trim();
      const res = await fetch(`${API_BASE_URL}/reservations/manage/${encodeURIComponent(token)}/cancel`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(reason ? { reason } : {}),
      });
      const payload = await res.json().catch(() => null);
      if (!res.ok || !payload?.success) {
        throw new Error(payload?.message || 'Không hủy được đơn đặt bàn.');
      }
      setReservation(payload.data as PublicReservation);
      setView('cancelled');
    } catch (err) {
      setNotice(err instanceof Error ? err.message : 'Không hủy được đơn đặt bàn.');
    } finally {
      setBusy(false);
    }
  };

  const reschedule = async () => {
    if (!selectedSlot) return;
    setBusy(true);
    setNotice(null);
    try {
      const res = await fetch(`${API_BASE_URL}/reservations/manage/${encodeURIComponent(token)}/reschedule`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ newReservationTime: selectedSlot }),
      });
      const payload = await res.json().catch(() => null);
      if (!res.ok || !payload?.success) {
        throw new Error(payload?.message || 'Không đổi được giờ đặt bàn.');
      }
      setReservation(payload.data as PublicReservation);
      setView('rescheduled');
    } catch (err) {
      // Slot may have just been taken by someone else: refresh the grid.
      setNotice(err instanceof Error ? err.message : 'Không đổi được giờ đặt bàn.');
      if (selectedDate) void loadSlots(selectedDate);
    } finally {
      setBusy(false);
    }
  };

  const isActive = reservation && (reservation.status === 'CONFIRMED' || reservation.status === 'PENDING');
  const pastCutoff = reservation ? new Date(reservation.reservationTime).getTime() <= Date.now() : false;
  const canChange = Boolean(isActive) && !pastCutoff && view !== 'rescheduled' && view !== 'cancelled';

  return (
    <main style={{ minHeight: '100vh', background: '#F5F2EA', padding: '32px 16px', fontFamily: 'system-ui, sans-serif' }}>
      <section
        style={{
          maxWidth: 520, margin: '0 auto', background: '#FFFFFF', borderRadius: 16,
          border: '1px solid #E9E4DC', padding: 28, color: '#2B2118',
          boxShadow: '0 12px 32px rgba(140, 29, 44, 0.12)',
        }}
      >
        <Link href="/" style={{ textDecoration: 'none', color: 'inherit', display: 'block' }}>
          <span style={{ fontSize: 13, letterSpacing: 2, color: '#8C1D2C', fontWeight: 700 }}>NHÀ HÀNG</span>
          <h1 style={{ margin: '2px 0 4px', fontSize: 28, color: '#8C1D2C' }}>Phố Cổ</h1>
        </Link>
        <p style={{ margin: '0 0 8px', color: '#7A6A58' }}>Quản lý đặt bàn</p>

        {loading && <p>Đang tải thông tin đặt bàn…</p>}
        {!loading && error && (
          <div>
            <p style={{ color: '#B3261E', fontWeight: 600 }}>{error}</p>
            <p>
              Liên kết có thể đã hết hạn vào giờ đặt bàn hoặc không còn hiệu lực sau khi
              đổi giờ/hủy. Quý khách vui lòng gọi hotline{' '}
              <a href={`tel:${HOTLINE}`} style={{ color: '#8C1D2C', fontWeight: 700 }}>{HOTLINE}</a>{' '}
              để nhà hàng hỗ trợ trực tiếp.
            </p>
            <Link href="/" style={{ ...primaryButton, display: 'inline-block', width: 'auto', textDecoration: 'none' }}>
              Đặt bàn mới
            </Link>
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

            {notice && (
              <p style={{ background: '#F5F2EA', border: '1px solid #E9E4DC', borderRadius: 8, padding: 12 }}>{notice}</p>
            )}

            {view === 'rescheduled' && (
              <div>
                <p style={{ fontWeight: 700, fontSize: 17, color: '#8C1D2C' }}>Đã đổi giờ đặt bàn thành công</p>
                <p>
                  Giờ mới: <strong>{formatDateTime(reservation.reservationTime)}</strong>.
                  {reservation.maskedCustomerEmail
                    ? ` Email xác nhận giờ mới kèm liên kết quản lý mới đã được gửi tới ${reservation.maskedCustomerEmail}; liên kết trong email cũ không còn hiệu lực.`
                    : ' Liên kết trong email cũ không còn hiệu lực.'}
                </p>
                <p>Nhà hàng giữ bàn tối đa 15 phút kể từ giờ đặt mới. Hẹn gặp quý khách tại Phố Cổ!</p>
              </div>
            )}

            {view === 'cancelled' && (
              <div>
                <p style={{ fontWeight: 700, fontSize: 17, color: '#8C1D2C' }}>Đã hủy đặt bàn</p>
                <p>
                  Đơn đặt bàn {reservation.shortCode ?? ''} đã được hủy và bàn đã được giải phóng.
                  {reservation.maskedCustomerEmail
                    ? ` Email xác nhận hủy đã được gửi tới ${reservation.maskedCustomerEmail}.`
                    : ''}
                </p>
                <Link href="/" style={{ ...primaryButton, display: 'inline-block', width: 'auto', textDecoration: 'none' }}>
                  Đặt bàn mới
                </Link>
              </div>
            )}

            {canChange && pastCutoff === false && (
              <p style={{ color: '#7A6A58', fontSize: 14 }}>
                Quý khách có thể đổi giờ hoặc hủy trực tuyến <strong>trước giờ đặt bàn</strong>.
                Sau giờ đặt, vui lòng gọi hotline {HOTLINE} để nhà hàng hỗ trợ.
              </p>
            )}
            {isActive && pastCutoff && view !== 'rescheduled' && view !== 'cancelled' && (
              <p style={{ background: '#F5F2EA', border: '1px solid #E9E4DC', borderRadius: 8, padding: 12 }}>
                Đã quá hạn đổi/hủy trực tuyến. Vui lòng gọi nhà hàng qua hotline{' '}
                <a href={`tel:${HOTLINE}`} style={{ color: '#8C1D2C', fontWeight: 700 }}>{HOTLINE}</a>{' '}
                để được hỗ trợ.
              </p>
            )}

            {canChange && view === 'choose' && (
              <div style={{ display: 'grid', gap: 12, marginTop: 8 }}>
                <button type="button" onClick={() => setView('reschedule')} style={{ ...primaryButton, cursor: 'pointer' }}>
                  Đổi giờ đặt bàn
                </button>
                <button
                  type="button"
                  onClick={() => setView('cancel')}
                  style={{
                    width: '100%', padding: '12px 16px', borderRadius: 10,
                    border: '1px solid #B3261E', background: '#FFFFFF', color: '#B3261E',
                    fontWeight: 700, fontSize: 15, cursor: 'pointer',
                  }}
                >
                  Hủy đặt bàn
                </button>
              </div>
            )}

            {canChange && view === 'reschedule' && (
              <div style={{ marginTop: 8 }}>
                <p style={{ margin: '0 0 12px' }}>
                  Giờ hiện tại: <strong>{formatDateTime(reservation.reservationTime)}</strong>
                </p>
                <label htmlFor="reschedule-date" style={{ display: 'block', fontWeight: 600, marginBottom: 8 }}>
                  Chọn ngày mới
                </label>
                <select
                  id="reschedule-date"
                  value={selectedDate}
                  onChange={(e) => setSelectedDate(e.target.value)}
                  style={{
                    width: '100%', padding: 12, borderRadius: 8, border: '1px solid #CBB79B',
                    boxSizing: 'border-box', fontSize: 15, background: '#FFFFFF',
                  }}
                >
                  {dateChoices.map((date) => (
                    <option key={date} value={date}>{formatDateLabel(date)}</option>
                  ))}
                  {selectedDate && !dateChoices.includes(selectedDate) && (
                    <option value={selectedDate}>{formatDateLabel(selectedDate)}</option>
                  )}
                </select>

                <p style={{ fontWeight: 600, margin: '16px 0 8px' }}>Chọn khung giờ còn trống</p>
                {slotsLoading && <p>Đang kiểm tra khung giờ trống…</p>}
                {!slotsLoading && slots.length > 0 && (
                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(76px, 1fr))', gap: 8 }}>
                    {slots.map((slot) => {
                      const selected = selectedSlot === slot.reservationTime;
                      return (
                        <button
                          key={slot.reservationTime}
                          type="button"
                          disabled={!slot.available || busy}
                          onClick={() => setSelectedSlot(slot.reservationTime)}
                          aria-pressed={selected}
                          style={{
                            padding: '10px 4px', borderRadius: 8, fontSize: 15, fontWeight: 600,
                            border: selected ? '2px solid #8C1D2C' : '1px solid #CBB79B',
                            background: selected ? '#8C1D2C' : slot.available ? '#FFFFFF' : '#F5F2EA',
                            color: selected ? '#FFFFFF' : slot.available ? '#2B2118' : '#B8A88F',
                            cursor: slot.available ? 'pointer' : 'not-allowed',
                            textDecoration: slot.available ? 'none' : 'line-through',
                          }}
                        >
                          {slot.time}
                        </button>
                      );
                    })}
                  </div>
                )}
                {!slotsLoading && slots.length > 0 && !slots.some((s) => s.available) && (
                  <p>Ngày này không còn khung giờ trống cho bàn của quý khách. Quý khách chọn ngày khác hoặc gọi hotline {HOTLINE}.</p>
                )}

                <button
                  type="button"
                  onClick={reschedule}
                  disabled={busy || !selectedSlot}
                  style={{
                    ...primaryButton, marginTop: 16,
                    opacity: busy || !selectedSlot ? 0.45 : 1,
                    cursor: busy ? 'wait' : selectedSlot ? 'pointer' : 'not-allowed',
                  }}
                >
                  {busy ? 'Đang đổi giờ…' : 'Xác nhận đổi giờ'}
                </button>
                <p style={{ textAlign: 'center', margin: '18px 0 0' }}>
                  <button
                    type="button"
                    onClick={() => { setNotice(null); setView('cancel'); }}
                    disabled={busy}
                    style={{
                      background: 'none', border: 'none', padding: 4, fontSize: 14,
                      color: '#B3261E', textDecoration: 'underline', cursor: 'pointer',
                    }}
                  >
                    Hủy đặt bàn
                  </button>
                </p>
              </div>
            )}

            {canChange && view === 'cancel' && (
              <div style={{ marginTop: 8 }}>
                <p style={{ fontWeight: 600, fontSize: 16 }}>Quý khách chắc chắn muốn hủy đơn đặt bàn này?</p>
                <p>
                  Mở liên kết trong email chưa hủy đặt bàn. Đơn chỉ bị hủy khi quý khách
                  bấm nút Xác nhận hủy bên dưới.
                </p>
                <label htmlFor="cancel-reason" style={{ display: 'block', fontWeight: 600, margin: '16px 0 8px' }}>
                  Lý do hủy (không bắt buộc)
                </label>
                <textarea
                  id="cancel-reason"
                  value={cancelReason}
                  onChange={(e) => setCancelReason(e.target.value)}
                  maxLength={500}
                  rows={3}
                  placeholder="Ví dụ: Gia đình có việc đột xuất"
                  style={{
                    width: '100%', padding: 12, borderRadius: 8, border: '1px solid #CBB79B',
                    boxSizing: 'border-box', fontSize: 15, fontFamily: 'inherit', resize: 'vertical',
                  }}
                />
                <div style={{ display: 'flex', gap: 10, marginTop: 16 }}>
                  <button
                    type="button"
                    onClick={() => { setNotice(null); setView('choose'); }}
                    disabled={busy}
                    style={{ ...primaryButton, flex: 1.4, cursor: 'pointer' }}
                  >
                    Giữ lại đơn
                  </button>
                  <button
                    type="button"
                    onClick={cancel}
                    disabled={busy}
                    style={{
                      flex: 1, padding: '12px 16px', borderRadius: 10,
                      border: '1px solid #B3261E', background: '#FFFFFF', color: '#B3261E',
                      fontWeight: 700, fontSize: 15, cursor: busy ? 'wait' : 'pointer',
                    }}
                  >
                    {busy ? 'Đang hủy…' : 'Xác nhận hủy'}
                  </button>
                </div>
              </div>
            )}
          </div>
        )}

        <footer style={{ borderTop: '1px solid #E9E4DC', marginTop: 28, paddingTop: 16, color: '#7A6A58', fontSize: 14, lineHeight: 1.7 }}>
          <div>
            Hotline:{' '}
            <a href={`tel:${HOTLINE}`} style={{ color: '#8C1D2C', fontWeight: 700, textDecoration: 'none' }}>{HOTLINE}</a>
          </div>
          <div>Địa chỉ: {ADDRESS}</div>
          <div>
            <a href={MAPS_URL} target="_blank" rel="noreferrer" style={{ color: '#8C1D2C', fontWeight: 600 }}>
              Chỉ đường trên Google Maps
            </a>
          </div>
        </footer>
      </section>
    </main>
  );
}
