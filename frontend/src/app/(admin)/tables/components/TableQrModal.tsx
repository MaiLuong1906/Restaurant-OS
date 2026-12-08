'use client';

import * as React from 'react';
import QRCode from 'qrcode';
import { QrCode, Copy, Check, Printer, RefreshCw, ExternalLink, X, Loader2 } from 'lucide-react';
import type { AdminTableDto } from '@/services/adminFloorPlanService';
import { buildCustomerQrUrl } from '../tables-helpers';

interface TableQrModalProps {
  table: AdminTableDto | null;
  canRegenerate: boolean;
  isSubmitting: boolean;
  onClose: () => void;
  onRegenerateQr: (tableId: string) => Promise<void>;
}

export function TableQrModal({
  table,
  canRegenerate,
  isSubmitting,
  onClose,
  onRegenerateQr,
}: TableQrModalProps) {
  const [copied, setCopied] = React.useState(false);
  const [qrDataUrl, setQrDataUrl] = React.useState<string | null>(null);
  const [qrError, setQrError] = React.useState<string | null>(null);

  const origin =
    typeof window !== 'undefined' ? window.location.origin : 'http://localhost:3000';
  const qrUrl = table ? buildCustomerQrUrl(origin, table.id, table.qrCodeToken) : '';

  React.useEffect(() => {
    if (!table || !qrUrl) {
      setQrDataUrl(null);
      setQrError(null);
      return;
    }

    let cancelled = false;
    setQrError(null);

    QRCode.toDataURL(qrUrl, {
      width: 240,
      margin: 2,
      errorCorrectionLevel: 'M',
      color: {
        dark: '#1C1917',
        light: '#FFFFFF',
      },
    })
      .then((url) => {
        if (!cancelled) setQrDataUrl(url);
      })
      .catch(() => {
        if (!cancelled) {
          setQrDataUrl(null);
          setQrError('Không thể tạo ảnh mã QR cục bộ.');
        }
      });

    return () => {
      cancelled = true;
    };
  }, [table, qrUrl]);

  if (!table) return null;

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(qrUrl);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      // ignore clipboard errors in restricted environments
    }
  };

  const handlePrint = () => {
    if (!qrDataUrl) return;
    const win = window.open('', '_blank', 'width=420,height=560');
    if (!win) return;
    win.document.write(`
      <!doctype html>
      <html>
        <head>
          <meta charset="utf-8" />
          <title>QR ${table.tableNumber}</title>
          <style>
            body { font-family: system-ui, sans-serif; text-align: center; padding: 28px; color: #1c1917; }
            .card { border: 2px solid #292524; border-radius: 16px; padding: 24px; max-width: 320px; margin: 0 auto; }
            h1 { margin: 0 0 4px; font-size: 24px; }
            p { margin: 0 0 16px; color: #57534e; font-size: 13px; }
            img { width: 220px; height: 220px; border: 1px solid #e7e5e4; border-radius: 12px; }
          </style>
        </head>
        <body>
          <div class="card">
            <h1>${table.tableNumber}</h1>
            <p>${table.zoneName ?? 'Khu vực chung'} · ${table.capacity} chỗ · Quét QR để gọi món</p>
            <img src="${qrDataUrl}" alt="QR ${table.tableNumber}" />
          </div>
          <script>window.onload = () => { window.print(); };</script>
        </body>
      </html>
    `);
    win.document.close();
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={`Mã QR ${table.tableNumber}`}
      className="fixed inset-0 bg-stone-900/50 z-50 flex items-center justify-center p-4 backdrop-blur-xs"
    >
      <div className="bg-white rounded-xl max-w-md w-full p-6 shadow-xl border border-ops-border space-y-4">
        <div className="flex items-center justify-between pb-3 border-b border-ops-border">
          <div className="flex items-center gap-2">
            <QrCode className="w-5 h-5 text-ops-brand" />
            <div>
              <h3 className="font-ops text-base font-bold text-ops-ink">
                Mã QR Gọi Món — {table.tableNumber}
              </h3>
              <p className="text-[11px] text-stone-500">
                {table.zoneName ?? 'Chưa gán khu vực'} · {table.capacity} chỗ
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng mã QR"
            className="w-8 h-8 rounded-lg hover:bg-ops-bg text-ops-muted flex items-center justify-center cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex flex-col items-center gap-2 py-2">
          <div className="p-3 bg-white border-2 border-stone-200 rounded-xl shadow-2xs w-[244px] h-[244px] flex items-center justify-center">
            {qrError ? (
              <span className="text-xs text-rose-700 text-center px-3">{qrError}</span>
            ) : !qrDataUrl ? (
              <Loader2 className="w-6 h-6 animate-spin text-ops-brand" />
            ) : (
              /* eslint-disable-next-line @next/next/no-img-element */
              <img
                src={qrDataUrl}
                alt={`QR code cho ${table.tableNumber}`}
                width={216}
                height={216}
                className="rounded-lg"
              />
            )}
          </div>
          <p className="text-[11px] text-stone-500 text-center">
            Mã QR được tạo trực tiếp trên trình duyệt — không gửi mã bảo mật ra máy chủ ngoài.
          </p>
        </div>

        <div className="space-y-1.5">
          <span className="text-[11px] font-semibold text-stone-600 block">Đường dẫn trực tiếp:</span>
          <div className="flex items-center gap-1.5">
            <input
              type="text"
              readOnly
              value={qrUrl}
              className="flex-1 px-2.5 py-1.5 text-[11px] font-mono bg-ops-bg border border-ops-border rounded-lg text-stone-700"
            />
            <button
              type="button"
              onClick={handleCopy}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 bg-stone-100 hover:bg-stone-200 text-stone-800 text-xs font-bold rounded-lg cursor-pointer"
            >
              {copied ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5" />}
              <span>{copied ? 'Đã copy' : 'Copy'}</span>
            </button>
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2 pt-3 border-t border-ops-border">
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={!qrDataUrl}
              onClick={handlePrint}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-ops-brand hover:bg-ops-brand-dark disabled:opacity-50 text-white text-xs font-bold rounded-lg cursor-pointer"
            >
              <Printer className="w-3.5 h-3.5" />
              <span>In Phiếu QR</span>
            </button>
            <a
              href={qrUrl}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-stone-100 hover:bg-stone-200 text-stone-800 text-xs font-bold rounded-lg"
            >
              <ExternalLink className="w-3.5 h-3.5" />
              <span>Mở Thử</span>
            </a>
          </div>

          {canRegenerate && (
            <button
              type="button"
              disabled={isSubmitting}
              onClick={() => onRegenerateQr(table.id)}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-amber-50 hover:bg-amber-100 text-amber-800 border border-amber-200 text-xs font-bold rounded-lg cursor-pointer disabled:opacity-50"
              title="Tạo token mới (vô hiệu hóa mã QR cũ đã in)"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${isSubmitting ? 'animate-spin' : ''}`} />
              <span>Làm Mới QR</span>
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
