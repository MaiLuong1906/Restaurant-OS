'use client';

import * as React from 'react';
import Link from 'next/link';
import { Menu, X } from 'lucide-react';
import { HomeHero } from '@/components/guest/HomeHero';
import { FeaturedDishes } from '@/components/guest/FeaturedDishes';
import { AboutSection } from '@/components/guest/AboutSection';
import { GuestFooter } from '@/components/guest/GuestFooter';
import { AiChatWidget } from '@/components/guest/AiChatWidget';

export default function GuestHomePage() {
  const [mobileMenuOpen, setMobileMenuOpen] = React.useState(false);

  const handleBooking = () => {
    setMobileMenuOpen(false);
    if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('phoco:open-booking'));
    }
  };

  const navLinks = [
    { label: 'Thực đơn', href: '/menu', isExternal: false },
    { label: 'Về quán', href: '#about', isExternal: false },
    { label: 'Đặt bàn', href: '#booking', isExternal: false },
    { label: 'Ưu đãi', href: '#offers', isExternal: false },
    { label: 'Liên hệ', href: '#contact', isExternal: false },
    { label: 'Hub', href: '/hub', isExternal: false },
  ];

  return (
    <div className="min-h-screen bg-[#F5F2EA] text-[#141210] font-sans antialiased selection:bg-[#8C1D2C] selection:text-white">
      {/* Top Navbar */}
      <header className="fixed top-0 left-0 right-0 z-50 bg-[#F5F2EA]/95 backdrop-blur-md border-b border-[#E9E4DC]">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 flex items-center justify-between">
          {/* Brand */}
          <Link
            href="/"
            className="min-h-[48px] px-1 text-xl font-bold tracking-tight text-[#8C1D2C] flex items-center gap-2"
          >
            <span className="w-2 h-2 rounded-full bg-[#8C1D2C]" />
            Phố Cổ
          </Link>

          {/* Desktop Nav */}
          <nav className="hidden md:flex items-center gap-4">
            {navLinks.map((item) => (
              <Link
                key={item.href}
                href={item.href}
                className="min-h-[48px] px-3 inline-flex items-center text-sm font-medium text-[#7A6A58] hover:text-[#141210] transition-colors"
              >
                {item.label}
              </Link>
            ))}
          </nav>

          {/* Right Actions (Desktop) */}
          <div className="hidden md:flex items-center gap-3">
            <button
              type="button"
              onClick={handleBooking}
              className="inline-flex items-center justify-center min-h-[48px] px-5 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-colors active:scale-[0.98] shadow-xs"
            >
              Đặt bàn
            </button>
          </div>

          {/* Mobile Actions */}
          <div className="flex md:hidden items-center gap-2">
            <button
              type="button"
              onClick={handleBooking}
              className="inline-flex items-center justify-center min-h-[48px] px-4 py-2 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-xs font-semibold active:scale-[0.98]"
            >
              Đặt bàn
            </button>
            <button
              type="button"
              onClick={() => setMobileMenuOpen((prev) => !prev)}
              aria-label="Toggle navigation menu"
              aria-expanded={mobileMenuOpen}
              className="min-h-[48px] min-w-[48px] inline-flex items-center justify-center p-2.5 rounded-lg text-[#7A6A58] hover:text-[#141210] hover:bg-[#E9E4DC]/50 transition-colors"
            >
              {mobileMenuOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
            </button>
          </div>
        </div>

        {/* Mobile Dropdown Menu */}
        {mobileMenuOpen && (
          <div className="md:hidden border-b border-[#E9E4DC] bg-[#F5F2EA] px-4 pt-2 pb-4 space-y-1 shadow-sm">
            {navLinks.map((item) => (
              <Link
                key={item.href}
                href={item.href}
                onClick={() => setMobileMenuOpen(false)}
                className="min-h-[48px] flex items-center px-3 py-2.5 rounded-lg text-sm font-medium text-[#141210] hover:bg-white transition-colors"
              >
                {item.label}
              </Link>
            ))}
            <div className="pt-2">
              <button
                type="button"
                onClick={handleBooking}
                className="w-full flex items-center justify-center min-h-[48px] px-4 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold active:scale-[0.98]"
              >
                Đặt bàn ngay
              </button>
            </div>
          </div>
        )}
      </header>

      {/* Main Content */}
      <main>
        {/* Full-viewport Hero */}
        <HomeHero onBookTable={handleBooking} />

        {/* Featured Dishes Section */}
        <FeaturedDishes />

        {/* About Section */}
        <AboutSection />

        {/* Table Reservation Showcase Section (G0) */}
        <section id="booking" className="py-16 px-4 sm:px-6 lg:px-8 max-w-7xl mx-auto border-t border-[#E9E4DC]">
          <div className="rounded-lg bg-white border border-[#E9E4DC] p-6 sm:p-10 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-6 shadow-xs">
            <div className="space-y-3 max-w-2xl">
              <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#F5F2EA] text-xs font-semibold text-[#8C1D2C]">
                Đặt Bàn Trực Tuyến
              </div>
              <h2 className="text-2xl sm:text-3xl font-bold text-[#141210] tracking-tight">
                Đặt bàn nhanh qua Trợ lý AI Phố Cổ
              </h2>
              <p className="text-sm sm:text-base text-[#7A6A58] leading-relaxed">
                Không cần đăng nhập tài khoản — chỉ cần chọn khung giờ, số lượng khách và khu vực bàn mong muốn. Trợ lý AI Phố Cổ sẽ gợi ý bàn phù hợp và hỗ trợ tư vấn thực đơn ngay tức thì.
              </p>
            </div>
            <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-3 shrink-0">
              <button
                type="button"
                onClick={handleBooking}
                className="inline-flex items-center justify-center min-h-[48px] px-6 py-3 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-colors active:scale-[0.98] shadow-xs"
              >
                Đặt bàn với Phố Cổ AI
              </button>
              <Link
                href="/menu"
                className="inline-flex items-center justify-center min-h-[48px] px-6 py-3 rounded-lg border border-[#E9E4DC] bg-[#F5F2EA] hover:bg-[#E9E4DC]/60 text-[#141210] text-sm font-semibold transition-colors active:scale-[0.98]"
              >
                Xem thực đơn
              </Link>
            </div>
          </div>
        </section>

        {/* Offers Section */}
        <section id="offers" className="py-16 px-4 sm:px-6 lg:px-8 max-w-7xl mx-auto border-t border-[#E9E4DC]">
          <div className="max-w-3xl space-y-4">
            <h2 className="text-2xl sm:text-3xl font-bold text-[#141210] tracking-tight">
              Ưu đãi hôm nay
            </h2>
            <p className="text-sm sm:text-base text-[#7A6A58] leading-relaxed">
              Nhận ngay voucher ưu đãi đặt bàn sớm trong khung giờ vàng và các combo trải nghiệm ẩm thực đặc sắc khi trò chuyện cùng Trợ lý ẩm thực Phố Cổ.
            </p>
          </div>
        </section>
      </main>

      {/* Guest Footer */}
      <GuestFooter />

      {/* AI Chat Widget */}
      <AiChatWidget />
    </div>
  );
}
