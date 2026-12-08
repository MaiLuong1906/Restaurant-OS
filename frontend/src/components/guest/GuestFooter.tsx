import * as React from 'react';
import { HomepageSectionBg } from './HomepageSectionBg';
import { RevealSection } from './RevealSection';

const MOCK_HOURS = [
  { day: 'Thứ Hai', lunch: '12-3:00pm', dinner: '6-10pm' },
  { day: 'Thứ Ba', lunch: '12-3:00pm', dinner: '6-10pm' },
  { day: 'Thứ Tư', lunch: '12-3:00pm', dinner: '6-10pm' },
  { day: 'Thứ Năm', lunch: '12-3:00pm', dinner: '6-10pm' },
  { day: 'Thứ Sáu', lunch: '12-3:00pm', dinner: '6-10pm' },
  { day: 'Thứ Bảy', lunch: '12-3:00pm', dinner: '6-10pm' },
  { day: 'Chủ Nhật', lunch: '12-3:00pm', dinner: '6-10pm' },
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
      label: 'X / Twitter',
      svg: (
        <svg viewBox="0 0 24 24" className="w-5 h-5 fill-current" aria-hidden="true">
          <path d="M23.953 4.57a10 10 0 01-2.825.775 4.958 4.958 0 002.163-2.723c-.951.555-2.005.959-3.127 1.184a4.92 4.92 0 00-8.384 4.482C7.69 8.095 4.067 6.13 1.64 3.162a4.822 4.822 0 00-.666 2.475c0 1.71.87 3.213 2.188 4.096a4.904 4.904 0 01-2.228-.616v.06a4.923 4.923 0 003.946 4.827 4.996 4.996 0 01-2.212.085 4.936 4.936 0 004.604 3.417 9.867 9.867 0 01-6.102 2.105c-.39 0-.779-.023-1.17-.067a13.995 13.995 0 007.557 2.209c9.053 0 13.998-7.496 13.998-13.985 0-.21 0-.42-.015-.63A9.935 9.935 0 0024 4.59z" />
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
    {
      label: 'Link',
      svg: (
        <svg viewBox="0 0 24 24" className="w-5 h-5 fill-current" aria-hidden="true">
          <path d="M16.02 6c1.32 0 2.45.48 3.38 1.44.93.93 1.4 2.06 1.4 3.38 0 1.32-.47 2.46-1.4 3.43-.93.93-2.06 1.4-3.38 1.4h-3.88v-1.85h3.88c.81 0 1.5-.29 2.07-.86.6-.6.9-1.31.9-2.12 0-.81-.3-1.5-.9-2.07-.57-.6-1.26-.9-2.07-.9h-3.88V6h3.88zM7.37 11.77v-1.89h7.66v1.89H7.37zm-3.11-3.02c-.57.57-.86 1.26-.86 2.07 0 .81.29 1.52.86 2.12.6.57 1.31.86 2.12.86h3.88v1.85H6.38c-1.32 0-2.45-.47-3.38-1.4C2.07 13.28 1.6 12.14 1.6 10.82c0-1.32.47-2.45 1.4-3.38.93-.96 2.06-1.44 3.38-1.44h3.88v1.85H6.38c-.81 0-1.52.3-2.12.9z" />
        </svg>
      ),
    },
  ];

  return (
    <div className={`flex items-center justify-center gap-1.5 ${className}`}>
      {icons.map((item) => (
        <a
          key={item.label}
          href="#"
          aria-label={item.label}
          className="min-h-[48px] min-w-[48px] inline-flex items-center justify-center rounded-lg hover:text-[#8C1D2C] hover:bg-[#E9E4DC]/50 transition-colors"
        >
          {item.svg}
        </a>
      ))}
    </div>
  );
}

export function GuestFooter() {
  return (
    <footer className="relative overflow-hidden bg-[#141210] border-t border-[#E9E4DC] text-[#F5F2EA]">
      <HomepageSectionBg
        desktopSrc="/images/homepage/desktop-01-pho-den-long.png"
        desktopAlt="Phố đèn lồng Phố Cổ"
        mobileSharpSrc="/images/homepage/mobile-01-hang-den-long.png"
        mobileBlurSrc="/images/homepage/mobile-02-cau-den-long-dem.png"
        mobileAlt="Hàng đèn lồng Phố Cổ"
      />
      {/* MOCK — thay bằng dữ liệu thật của Phố Cổ */}
      <div className="relative z-10 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-14 lg:py-16 rounded-lg">
        <RevealSection>
        <div className="bg-[#141210]/60 backdrop-blur-xs border border-[#F5F2EA]/15 rounded-lg p-6 sm:p-10">
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-12 items-start">
          {/* Cột trái — CONTACT */}
          <div className="flex flex-col items-center text-center space-y-4">
            <h4 className="font-display text-lg sm:text-xl font-bold uppercase tracking-[0.2em] text-[#F5F2EA]">
              CONTACT
            </h4>
            <p className="text-sm leading-relaxed text-[#F5F2EA]">
              50 Connaught Street
              <br />
              London W2 2AA
            </p>
            <p className="text-sm leading-relaxed">
              <a
                href="#"
                className="text-[#F5F2EA] underline hover:text-[#F5F2EA]/80 transition-colors"
              >
                info@bombay-palace.co.uk
              </a>
              <br />
              <a
                href="#"
                className="text-[#F5F2EA] underline hover:text-[#F5F2EA]/80 transition-colors"
              >
                +44 20 7723 8855
              </a>
            </p>
            <div className="pt-2">
              <a
                href="#"
                className="inline-flex items-center justify-center min-h-[48px] px-7 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-sm font-semibold transition-colors active:scale-[0.98]"
              >
                Để lại đánh giá
              </a>
            </div>
          </div>

          {/* Cột giữa — Social + chi nhánh */}
          <div className="flex flex-col items-center justify-center text-center space-y-6 lg:pt-2">
            <SocialIconRow className="text-[#F5F2EA]" />
            <p className="text-xs sm:text-sm text-[#F5F2EA]/75 leading-relaxed max-w-xs">
              London / Beverley Hills / Kuala Lumpur / Toronto / Brampton
            </p>
          </div>

          {/* Cột phải — HOURS (Bảng 3 cột Day | Lunch | Dinner, đủ 7 ngày Thứ Hai–Chủ Nhật) */}
          <div className="flex flex-col items-center text-center space-y-4">
            <h4 className="font-display text-lg sm:text-xl font-bold uppercase tracking-[0.2em] text-[#F5F2EA]">
              HOURS
            </h4>
            <div className="w-full max-w-sm overflow-x-auto">
              <table className="w-full text-xs sm:text-sm border-collapse">
                <thead>
                  <tr className="border-b border-[#F5F2EA]/25 text-[#F5F2EA]">
                    <th scope="col" className="py-2 px-2 text-left font-bold">
                      Day
                    </th>
                    <th scope="col" className="py-2 px-2 text-center font-bold">
                      Lunch
                    </th>
                    <th scope="col" className="py-2 px-2 text-right font-bold">
                      Dinner
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F5F2EA]/15">
                  {MOCK_HOURS.map((row) => (
                    <tr key={row.day}>
                      <td className="py-2 px-2 text-left font-medium text-[#F5F2EA]">{row.day}</td>
                      <td className="py-2 px-2 text-center text-[#F5F2EA]/75 ops-nums">{row.lunch}</td>
                      <td className="py-2 px-2 text-right text-[#F5F2EA]/75 ops-nums">{row.dinner}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>

        {/* Dòng bản quyền tối giản dưới cùng */}
        <div className="mt-12 pt-6 border-t border-[#F5F2EA]/20 flex flex-col sm:flex-row items-center justify-between gap-2 text-xs text-[#F5F2EA]/75">
          <p>© 2026 Phố Cổ. Bảo lưu mọi quyền.</p>
          <p>Ẩm thực truyền thống Hà Nội · Mở cửa 10:00 – 22:30 hàng ngày</p>
        </div>
      </div>
      </RevealSection>
      </div>
    </footer>
  );
}
