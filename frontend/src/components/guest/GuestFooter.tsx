import * as React from 'react';
import Link from 'next/link';

export function GuestFooter() {
  const quickLinks = [
    { label: 'Trang chủ', href: '#top' },
    { label: 'Thực đơn', href: '/menu' },
    { label: 'Thư viện', href: '#featured' },
    { label: 'Đặt bàn', href: '#booking' },
    { label: 'Liên hệ', href: '#contact' },
  ];

  return (
    <footer className="bg-[#141210] border-t border-[#2C2620] text-[#A89B8C]">
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-8">
        <div className="flex flex-col md:flex-row items-center justify-between gap-4">
          {/* Brand */}
          <div className="flex items-center gap-2">
            <span className="w-2 h-2 rounded-full bg-[#8C1D2C]" />
            <span className="text-lg font-bold tracking-tight text-[#F5F2EA]">Phố Cổ</span>
            <span className="text-xs text-[#A89B8C] ml-2">
              · 12 Hàng Bè, Hoàn Kiếm, Hà Nội
            </span>
          </div>

          {/* Minimal Quick Buttons */}
          <div className="flex flex-wrap items-center justify-center gap-2">
            {quickLinks.map((item) => (
              <Link
                key={item.href}
                href={item.href}
                className="inline-flex items-center justify-center min-h-[48px] px-3.5 py-2 rounded-lg text-xs font-semibold text-[#F5F2EA] hover:bg-[#2C2620] transition-colors"
              >
                {item.label}
              </Link>
            ))}
          </div>
        </div>

        {/* Minimal Copyright Line */}
        <div className="mt-6 pt-6 border-t border-[#2C2620] flex flex-col sm:flex-row items-center justify-between gap-2 text-xs text-[#A89B8C]">
          <p>© 2026 Phố Cổ. Bảo lưu mọi quyền.</p>
          <p>Ẩm thực truyền thống Hà Nội · Mở cửa 10:00 – 22:30 hàng ngày</p>
        </div>
      </div>
    </footer>
  );
}
