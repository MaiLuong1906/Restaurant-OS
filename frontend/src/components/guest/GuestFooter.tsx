import * as React from 'react';
import { RevealSection } from './RevealSection';

const OPENING_HOURS = [
  { day: 'Thứ Hai', hours: '10:00 – 22:30' },
  { day: 'Thứ Ba', hours: '10:00 – 22:30' },
  { day: 'Thứ Tư', hours: '10:00 – 22:30' },
  { day: 'Thứ Năm', hours: '10:00 – 22:30' },
  { day: 'Thứ Sáu', hours: '10:00 – 22:30' },
  { day: 'Thứ Bảy', hours: '10:00 – 22:30' },
  { day: 'Chủ Nhật', hours: '10:00 – 22:30' },
];

export function SocialIconRow({ className = '' }: { className?: string }) {
  const icons = [
    {
      label: 'Instagram',
      svg: (
        <svg viewBox="0 0 24 24" className="w-5 h-5 fill-current" aria-hidden="true">
          <path d="M12 2.163c3.204 0 3.584.012 4.85.07 3.252.148 4.771 1.691 4.919 4.919.058 1.265.069 1.645.069 4.849 0 3.205-.012 3.584-.069 4.849-.149 3.225-1.664 4.771-4.919 4.919-1.266.058-1.644.07-4.85.07-3.204 0-3.584-.012-4.849-.07-3.26-.149-4.771-1.699-4.919-4.92-.058-1.265-.07-1.644-.07-4.849 0-3.204.013-3.583.07-4.849.149-3.227 1.664-4.771 4.919-4.919 1.266-.057 1.645-.069 4.849-.069zm0-2.163c-3.259 0-3.667.014-4.947.072-4.358.2-6.78 2.618-6.98 6.98-.059 1.281-.073 1.689-.073 4.948 0 3.259.014 3.668.072 4.948.2 4.358 2.618 6.78 6.98 6.98 1.281.058 1.689.072 4.948.072 3.259 0 3.668-.014 4.948-.072 4.354-.2 6.782-2.618 6.979-6.98.059-1.28.073-1.689.073-4.948 0-3.259-.014-3.667-.072-4.947-.196-4.354-2.617-6.78-6.979-6.98-1.281-.059-1.69-.073-4.949-.073zm0 5.838c-3.403 0-6.162 2.759-6.162 6.162s2.759 6.163 6.162 6.163 6.162-2.759 6.162-6.163c0-3.403-2.759-6.162-6.162-6.162zm0 10.162c-2.209 0-4-1.79-4-4 0-2.209 1.791-4 4-4s4 1.791 4 4c0 2.21-1.791 4-4 4zm6.406-11.845c-.796 0-1.441.645-1.441 1.44s.645 1.44 1.441 1.44c.795 0 1.439-.645 1.439-1.44s-.644-1.44-1.439-1.44z" />
        </svg>
      ),
    },
    {
      label: 'Facebook',
      svg: (
        <svg viewBox="0 0 24 24" className="w-5 h-5 fill-current" aria-hidden="true">
          <path d="M14.1 21v-8.2h2.8l.4-3.2h-3.2V7.5c0-.9.3-1.6 1.6-1.6h1.7V3c-.3 0-1.3-.1-2.5-.1-2.5 0-4.1 1.5-4.1 4.2v2.5H8v3.2h2.8V21h3.3z" />
        </svg>
      ),
    },
    {
      label: 'Email',
      svg: (
        <svg viewBox="0 0 24 24" className="w-5 h-5 fill-current" aria-hidden="true">
          <path d="M3 5v14h18V5H3zm16.2 2L12 11.7 4.8 7h14.4zM5 17V9.1l7 4.6 7-4.6V17H5z" />
        </svg>
      ),
    },
  ];

  return (
    <div className={`flex items-center justify-center gap-1.5 ${className}`}>
      {icons.map((item) => (
        <a
          key={item.label}
          href="#contact"
          aria-label={item.label}
          className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-lg text-[#F5F2EA] bg-[#F5F2EA]/10 hover:bg-[#8C1D2C] hover:text-white transition-colors"
        >
          {item.svg}
        </a>
      ))}
    </div>
  );
}

export function GuestFooter() {
  return (
    <footer data-bg-section="footer" className="relative z-10 overflow-hidden bg-transparent text-[#F5F2EA]">
      <div className="relative z-10 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-14 lg:py-16">
        <RevealSection>
          <div className="glass-panel p-6 sm:p-10">
            <div className="grid grid-cols-1 lg:grid-cols-3 gap-12 items-start">
              {/* Cột trái — LIÊN HỆ */}
              <div className="flex flex-col items-center text-center space-y-4">
                <h4 className="font-display text-lg sm:text-xl font-bold uppercase tracking-[0.2em] text-[#F5F2EA]">
                  LIÊN HỆ
                </h4>
                <p className="text-sm leading-relaxed text-[#F5F2EA]">
                  12 Hàng Bè, Hoàn Kiếm
                  <br />
                  Hà Nội
                </p>
                <p className="text-sm leading-relaxed">
                  <a
                    href="tel:0979880454"
                    className="text-[#F5F2EA] underline hover:text-[#F5F2EA]/80 transition-colors ops-nums"
                  >
                    0979880454
                  </a>
                </p>
                <div className="pt-2">
                  <a
                    href="#booking"
                    className="inline-flex items-center justify-center min-h-[48px] px-7 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-sm font-semibold transition-colors active:scale-[0.98]"
                  >
                    Đặt bàn
                  </a>
                </div>
              </div>

              {/* Cột giữa — Thương hiệu + Social */}
              <div className="flex flex-col items-center justify-center text-center space-y-6 lg:pt-2">
                <SocialIconRow />
                <p className="text-xs sm:text-sm text-[#F5F2EA]/75 leading-relaxed max-w-xs">
                  12 Hàng Bè, Hoàn Kiếm, Hà Nội · Ẩm thực truyền thống Hà Thành
                </p>
              </div>

              {/* Cột phải — GIỜ MỞ CỬA */}
              <div className="flex flex-col items-center text-center space-y-4">
                <h4 className="font-display text-lg sm:text-xl font-bold uppercase tracking-[0.2em] text-[#F5F2EA]">
                  GIỜ MỞ CỬA
                </h4>
                <div className="w-full max-w-sm overflow-x-auto">
                  <table className="w-full text-xs sm:text-sm border-collapse">
                    <thead>
                      <tr className="border-b border-[#F5F2EA]/25 text-[#F5F2EA]">
                        <th scope="col" className="py-2 px-2 text-left font-bold">
                          Ngày
                        </th>
                        <th scope="col" className="py-2 px-2 text-right font-bold">
                          Khung giờ
                        </th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#F5F2EA]/15">
                      {OPENING_HOURS.map((row) => (
                        <tr key={row.day}>
                          <td className="py-2 px-2 text-left font-medium text-[#F5F2EA]">{row.day}</td>
                          <td className="py-2 px-2 text-right text-[#F5F2EA]/75 ops-nums">{row.hours}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            </div>

            {/* Dòng bản quyền */}
            <div className="mt-12 pt-6 border-t border-[#F5F2EA]/20 flex flex-col sm:flex-row items-center justify-between gap-2 text-xs text-[#F5F2EA]/75">
              <p>© 2026 Phố Cổ. Bảo lưu mọi quyền.</p>
              <p>12 Hàng Bè, Hoàn Kiếm, Hà Nội · Mở cửa 10:00 – 22:30 hàng ngày</p>
            </div>
          </div>
        </RevealSection>
      </div>
    </footer>
  );
}
