'use client';

import * as React from 'react';
import Link from 'next/link';
import { Menu, X } from 'lucide-react';
import { SocialIconRow } from '../../../components/guest/GuestFooter';

const NAV_LINKS = [
  { label: 'Trang chủ', href: '/#top' },
  { label: 'Thực đơn', href: '/menu', active: true },
  { label: 'Khám phá', href: '/#kham-pha' },
  { label: 'Đánh giá', href: '/#danh-gia' },
  { label: 'Liên hệ', href: '/#contact' },
];

export function ShowcaseHeader() {
  const [mobileMenuOpen, setMobileMenuOpen] = React.useState(false);

  return (
    <header className="fixed top-0 left-0 right-0 z-50 bg-[#120b08]/85 backdrop-blur-md border-b border-[#F5F2EA]/10 text-[#F5F2EA]">
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 flex items-center justify-between">
        {/* Brand */}
        <Link
          href="/"
          className="min-h-[48px] px-2 rounded-lg text-xl font-bold tracking-tight text-[#F5F2EA] inline-flex items-center gap-2"
        >
          <span className="w-2 h-2 rounded-full bg-[#8C1D2C]" />
          Phố Cổ
        </Link>

        {/* Desktop Nav Links */}
        <nav className="hidden md:flex items-center gap-2" aria-label="Điều hướng chính">
          {NAV_LINKS.map((item) => (
            <Link
              key={item.label}
              href={item.href}
              aria-current={item.active ? 'page' : undefined}
              className={`min-h-[48px] px-3.5 rounded-lg inline-flex items-center justify-center text-sm font-semibold transition-colors ${
                item.active
                  ? 'text-[#F5F2EA] bg-[#8C1D2C]/80'
                  : 'text-[#F5F2EA]/85 hover:bg-[#F5F2EA]/10 hover:text-[#F5F2EA]'
              }`}
            >
              {item.label}
            </Link>
          ))}
        </nav>

        {/* Right Actions (Desktop): Social Icons + Single CTA "Đặt bàn" */}
        <div className="hidden md:flex items-center gap-3">
          <SocialIconRow className="gap-0.5 text-[#F5F2EA]" />
          <Link
            href="/#contact"
            className="inline-flex items-center justify-center min-h-[48px] px-5 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-sm font-semibold transition-colors active:scale-[0.98] shadow-xs"
          >
            Đặt bàn
          </Link>
        </div>

        {/* Mobile Menu Toggle */}
        <button
          type="button"
          onClick={() => setMobileMenuOpen((prev) => !prev)}
          aria-label={mobileMenuOpen ? 'Đóng menu điều hướng' : 'Mở menu điều hướng'}
          aria-expanded={mobileMenuOpen}
          className="md:hidden min-h-[48px] min-w-[48px] inline-flex items-center justify-center rounded-lg text-[#F5F2EA] hover:bg-[#F5F2EA]/10 transition-colors"
        >
          {mobileMenuOpen ? <X className="w-6 h-6" /> : <Menu className="w-6 h-6" />}
        </button>
      </div>

      {/* Mobile Navigation Drawer */}
      {mobileMenuOpen && (
        <div className="md:hidden border-t border-[#F5F2EA]/10 bg-[#120b08] px-4 py-4 space-y-2 shadow-lg">
          <nav className="flex flex-col space-y-1" aria-label="Điều hướng di động">
            {NAV_LINKS.map((item) => (
              <Link
                key={item.label}
                href={item.href}
                onClick={() => setMobileMenuOpen(false)}
                aria-current={item.active ? 'page' : undefined}
                className={`min-h-[48px] px-3 rounded-lg inline-flex items-center text-sm font-semibold transition-colors ${
                  item.active
                    ? 'text-[#F5F2EA] bg-[#8C1D2C]/80'
                    : 'text-[#F5F2EA]/85 hover:bg-[#F5F2EA]/10'
                }`}
              >
                {item.label}
              </Link>
            ))}
          </nav>
          <div className="pt-2 border-t border-[#F5F2EA]/10 flex flex-col gap-3">
            <Link
              href="/#contact"
              onClick={() => setMobileMenuOpen(false)}
              className="w-full inline-flex items-center justify-center min-h-[48px] px-5 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-sm font-semibold transition-colors"
            >
              Đặt bàn
            </Link>
            <SocialIconRow className="text-[#F5F2EA]" />
          </div>
        </div>
      )}
    </header>
  );
}
