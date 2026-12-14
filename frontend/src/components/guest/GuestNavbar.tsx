'use client';

import * as React from 'react';
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { SocialIconRow } from './GuestFooter';

export interface GuestNavbarProps {
  /** Khi đứng trên trang có nền tối đặc như /menu, giữ lớp kính mờ nhẹ ngay từ đầu để không chớp nền */
  solidBackdrop?: boolean;
  /** Callback mở modal đặt bàn khi đang ở Homepage */
  onBookTable?: () => void;
  /** Nhãn nút Đặt bàn */
  bookingLabel?: string;
}

export function GuestNavbar({
  solidBackdrop = false,
  onBookTable,
  bookingLabel = 'Đặt bàn',
}: GuestNavbarProps) {
  const pathname = usePathname() ?? '';
  const isHome = pathname === '/';
  const isMenu = pathname === '/menu' || pathname.startsWith('/menu/');

  const [mobileMenuOpen, setMobileMenuOpen] = React.useState(false);
  const [headerGlass, setHeaderGlass] = React.useState(solidBackdrop);
  const [headerHidden, setHeaderHidden] = React.useState(false);
  const lastScrollY = React.useRef(0);

  React.useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      setHeaderGlass(solidBackdrop || y > 40);
      if (y > 400 && y > lastScrollY.current + 4) {
        setHeaderHidden(true);
      } else if (y < lastScrollY.current - 4 || y <= 400) {
        setHeaderHidden(false);
      }
      lastScrollY.current = y;
    };
    onScroll();
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  }, [solidBackdrop]);

  React.useEffect(() => {
    const root = document.documentElement;
    if (mobileMenuOpen) {
      root.classList.add('menu-open');
    } else {
      root.classList.remove('menu-open');
    }
    return () => root.classList.remove('menu-open');
  }, [mobileMenuOpen]);

  React.useEffect(() => {
    if (!mobileMenuOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setMobileMenuOpen(false);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [mobileMenuOpen]);

  const handleBooking = () => {
    setMobileMenuOpen(false);
    if (onBookTable) {
      onBookTable();
      return;
    }
    if (isHome && typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('phoco:open-booking'));
    }
  };

  const navLinks = [
    { label: 'Trang chủ', href: isHome ? '#top' : '/#top', active: isHome },
    { label: 'Thực đơn', href: '/menu', active: isMenu },
    { label: 'Khám phá', href: isHome ? '#kham-pha' : '/#kham-pha', active: false },
    { label: 'Đánh giá', href: isHome ? '#kham-pha' : '/#kham-pha', active: false },
    { label: 'Liên hệ', href: isHome ? '#contact' : '/#contact', active: false },
  ];

  return (
    <>
      {/* 1. Top Navbar dùng chung cho cả / và /menu */}
      <header
        className={`site-header fixed top-0 left-0 right-0 z-50 transition-[transform,background-color,border-color] duration-300 ease-out motion-reduce:transition-none ${
          headerHidden && !mobileMenuOpen ? '-translate-y-full' : 'translate-y-0'
        } ${
          headerGlass && !mobileMenuOpen
            ? 'bg-[#140c09]/70 backdrop-blur-md saturate-130 border-b border-[#f5f2ea]/15'
            : 'bg-transparent border-b border-transparent'
        }`}
      >
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 flex items-center justify-between">
          {/* Brand */}
          <Link
            href="/"
            className="min-h-[48px] px-2 rounded-lg text-xl font-bold tracking-tight text-[#F5F2EA] inline-flex items-center gap-2"
          >
            <span className="w-2 h-2 rounded-full bg-[#8C1D2C]" />
            Phố Cổ
          </Link>

          {/* Desktop Nav Buttons */}
          <nav className="hidden md:flex items-center gap-2" aria-label="Điều hướng chính">
            {navLinks.map((item) => (
              <Link
                key={item.label}
                href={item.href}
                aria-current={item.active ? 'page' : undefined}
                className={`min-h-[48px] px-3.5 rounded-lg inline-flex items-center justify-center text-sm font-semibold transition-colors ${
                  item.active
                    ? 'text-[#F5F2EA] bg-[#F5F2EA]/15'
                    : 'text-[#F5F2EA]/90 hover:bg-[#F5F2EA]/15 hover:text-[#F5F2EA]'
                }`}
              >
                {item.label}
              </Link>
            ))}
          </nav>

          {/* Right Actions (Desktop): Social Icons -> Đăng nhập -> Đặt bàn */}
          <div className="hidden md:flex items-center gap-3">
            <SocialIconRow className="gap-1" />
            <Link
              href="/login"
              className="inline-flex items-center justify-center min-h-[48px] px-4 py-2.5 rounded-lg border border-[#F5F2EA]/25 bg-[#F5F2EA]/10 hover:bg-[#F5F2EA]/20 text-[#F5F2EA] text-sm font-semibold backdrop-blur-sm transition-colors"
            >
              Đăng nhập
            </Link>
            {onBookTable ? (
              <button
                type="button"
                onClick={handleBooking}
                className="btn-book inline-flex items-center justify-center min-h-[48px] px-5 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-[opacity,background-color,transform] active:scale-[0.98] shadow-xs cursor-pointer"
              >
                {bookingLabel}
              </button>
            ) : (
              <Link
                href="/#contact"
                className="btn-book inline-flex items-center justify-center min-h-[48px] px-5 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-[opacity,background-color,transform] active:scale-[0.98] shadow-xs"
              >
                {bookingLabel}
              </Link>
            )}
          </div>

          {/* Mobile Actions */}
          <div className="flex md:hidden items-center gap-2">
            {onBookTable ? (
              <button
                type="button"
                onClick={handleBooking}
                className="btn-book inline-flex items-center justify-center min-h-[48px] px-4 py-2 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-xs font-semibold transition-[opacity,background-color,transform] active:scale-[0.98] cursor-pointer"
              >
                {bookingLabel}
              </button>
            ) : (
              <Link
                href="/#contact"
                className="btn-book inline-flex items-center justify-center min-h-[48px] px-4 py-2 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-xs font-semibold transition-[opacity,background-color,transform] active:scale-[0.98]"
              >
                {bookingLabel}
              </Link>
            )}
            <button
              type="button"
              onClick={() => setMobileMenuOpen((prev) => !prev)}
              aria-label={mobileMenuOpen ? 'Đóng menu điều hướng' : 'Mở menu điều hướng'}
              aria-expanded={mobileMenuOpen}
              className="relative z-50 min-h-[48px] min-w-[48px] inline-flex flex-col items-center justify-center gap-[6px] p-2.5 rounded-lg text-[#F5F2EA] hover:bg-[#F5F2EA]/15 transition-colors cursor-pointer"
            >
              <span
                className={`block w-6 h-[2px] bg-[#F5F2EA] rounded-full transition-transform duration-300 ease-out motion-reduce:transition-none ${
                  mobileMenuOpen ? 'rotate-45 translate-y-[4px]' : ''
                }`}
              />
              <span
                className={`block w-6 h-[2px] bg-[#F5F2EA] rounded-full transition-transform duration-300 ease-out motion-reduce:transition-none ${
                  mobileMenuOpen ? '-rotate-45 -translate-y-[4px]' : ''
                }`}
              />
            </button>
          </div>
        </div>
      </header>

      {/* Fullscreen Mobile Menu (clip-path circle expand from hamburger) */}
      <div
        aria-hidden={!mobileMenuOpen}
        style={{
          clipPath: mobileMenuOpen
            ? 'circle(150% at calc(100% - 34px) 36px)'
            : 'circle(0px at calc(100% - 34px) 36px)',
          background:
            'radial-gradient(circle at top right, rgba(140, 29, 44, 0.35), transparent 55%), rgba(14, 8, 6, 0.92)',
        }}
        className={`fixed inset-0 z-40 md:hidden backdrop-blur-[22px] flex flex-col justify-between px-6 pt-24 pb-10 transition-[clip-path] duration-[850ms] ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:transition-none ${
          mobileMenuOpen ? 'pointer-events-auto' : 'pointer-events-none'
        }`}
      >
        <nav className="flex flex-col space-y-2" aria-label="Menu di động toàn màn hình">
          {navLinks.map((item, idx) => (
            <Link
              key={item.label}
              href={item.href}
              onClick={() => setMobileMenuOpen(false)}
              tabIndex={mobileMenuOpen ? 0 : -1}
              style={{
                fontSize: 'clamp(2rem, 9vw, 2.8rem)',
                transitionDelay: mobileMenuOpen ? `${250 + idx * 70}ms` : '0ms',
              }}
              className={`font-bold leading-tight py-1.5 transition-[opacity,transform] duration-500 ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:transition-none ${
                item.active ? 'text-[#f0a9a0]' : 'text-[#F5F2EA] hover:text-[#f0a9a0]'
              } ${mobileMenuOpen ? 'opacity-100 translate-y-0' : 'opacity-0 translate-y-4'}`}
            >
              {item.label}
            </Link>
          ))}
          <Link
            href="/login"
            onClick={() => setMobileMenuOpen(false)}
            tabIndex={mobileMenuOpen ? 0 : -1}
            style={{
              fontSize: 'clamp(2rem, 9vw, 2.8rem)',
              transitionDelay: mobileMenuOpen ? `${250 + navLinks.length * 70}ms` : '0ms',
            }}
            className={`font-bold leading-tight text-[#f0a9a0] hover:text-white py-1.5 transition-[opacity,transform] duration-500 ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:transition-none ${
              mobileMenuOpen ? 'opacity-100 translate-y-0' : 'opacity-0 translate-y-4'
            }`}
          >
            Đăng nhập
          </Link>
        </nav>

        <div className="space-y-5 pt-6 border-t border-[#F5F2EA]/15">
          <SocialIconRow className="justify-start gap-2" />
          <button
            type="button"
            onClick={handleBooking}
            tabIndex={mobileMenuOpen ? 0 : -1}
            className="w-full flex items-center justify-center min-h-[52px] px-6 py-3 rounded-xl bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-base font-semibold active:scale-[0.98] cursor-pointer"
          >
            Đặt bàn
          </button>
        </div>
      </div>
    </>
  );
}
