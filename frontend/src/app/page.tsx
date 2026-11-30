'use client';

import * as React from 'react';
import Link from 'next/link';
import { Inter_Tight } from 'next/font/google';
import { Menu, X, MapPin, Clock, Car, Wifi } from 'lucide-react';
import { HomeHero } from '@/components/guest/HomeHero';
import { FeaturedDishes } from '@/components/guest/FeaturedDishes';
import { AboutSection } from '@/components/guest/AboutSection';
import { GuestFooter, SocialIconRow } from '@/components/guest/GuestFooter';
import { AiChatWidget } from '@/components/guest/AiChatWidget';

const interTight = Inter_Tight({
  subsets: ['latin', 'vietnamese'],
  weight: ['400', '500', '600', '700'],
  display: 'swap',
});

const OPENING_HOURS = [
  { day: 'Thứ Hai', hours: '10:00 – 22:30' },
  { day: 'Thứ Ba', hours: '10:00 – 22:30' },
  { day: 'Thứ Tư', hours: '10:00 – 22:30' },
  { day: 'Thứ Năm', hours: '10:00 – 22:30' },
  { day: 'Thứ Sáu', hours: '10:00 – 22:30' },
  { day: 'Thứ Bảy', hours: '10:00 – 22:30' },
  { day: 'Chủ Nhật', hours: '10:00 – 22:30' },
];

export default function GuestHomePage() {
  const [mobileMenuOpen, setMobileMenuOpen] = React.useState(false);

  const handleBooking = () => {
    setMobileMenuOpen(false);
    if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('phoco:open-booking'));
    }
  };

  // 1. Nav: Trang chủ | Thực đơn | Thư viện | Đánh giá | Liên hệ (+ nút "Đặt bàn" thật, ≥48px)
  const navLinks = [
    { label: 'Trang chủ', href: '#top' },
    { label: 'Thực đơn', href: '/menu' },
    { label: 'Thư viện', href: '#featured' },
    { label: 'Đánh giá', href: '#about' },
    { label: 'Liên hệ', href: '#contact' },
  ];

  return (
    <div
      style={{ fontFamily: `${interTight.style.fontFamily}, "Inter Tight", var(--font-sans), sans-serif` }}
      className={`${interTight.className} min-h-screen bg-[#F5F2EA] text-[#141210] antialiased selection:bg-[#8C1D2C] selection:text-white`}
    >
      {/* 1. Top Navbar */}
      <header className="fixed top-0 left-0 right-0 z-50 bg-[#F5F2EA]/95 backdrop-blur-md border-b border-[#E9E4DC]">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 flex items-center justify-between">
          {/* Brand */}
          <Link
            href="/"
            className="min-h-[48px] px-2 rounded-lg text-xl font-bold tracking-tight text-[#8C1D2C] inline-flex items-center gap-2"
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
                className="min-h-[48px] px-3.5 rounded-lg inline-flex items-center justify-center text-sm font-semibold text-[#141210] hover:bg-[#E9E4DC]/60 transition-colors"
              >
                {item.label}
              </Link>
            ))}
          </nav>

          {/* Right Actions (Desktop): 5 Social Icons + Book Table Button */}
          <div className="hidden md:flex items-center gap-3">
            <SocialIconRow className="gap-0.5" />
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
              className="min-h-[48px] min-w-[48px] inline-flex items-center justify-center p-2.5 rounded-lg text-[#141210] hover:bg-[#E9E4DC]/60 transition-colors"
            >
              {mobileMenuOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
            </button>
          </div>
        </div>

        {/* Mobile Dropdown Menu */}
        {mobileMenuOpen && (
          <div className="md:hidden border-b border-[#E9E4DC] bg-[#F5F2EA] px-4 pt-2 pb-4 space-y-1.5 shadow-sm">
            {navLinks.map((item) => (
              <Link
                key={item.label}
                href={item.href}
                onClick={() => setMobileMenuOpen(false)}
                className="min-h-[48px] flex items-center px-3.5 py-2.5 rounded-lg text-sm font-semibold text-[#141210] bg-white/60 hover:bg-white border border-[#E9E4DC]/60 transition-colors"
              >
                {item.label}
              </Link>
            ))}
            <div className="pt-2 space-y-2">
              <SocialIconRow />
              <button
                type="button"
                onClick={handleBooking}
                className="w-full flex items-center justify-center min-h-[48px] px-4 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold active:scale-[0.98]"
              >
                Đặt bàn
              </button>
            </div>
          </div>
        )}
      </header>

      {/* Main Content */}
      <main>
        {/* 2. Hero: 1 ảnh món/quán full-bleed + tên "Phố Cổ" + nút "Đặt bàn" */}
        <HomeHero onBookTable={handleBooking} />

        {/* 3. Link nhanh (1 hàng, 4 ô nút thật): Thực đơn | Đặt bàn | Giao hàng & Mang về | Thư viện ảnh */}
        <section
          aria-label="Liên kết nhanh"
          className="bg-white border-b border-[#E9E4DC] py-6 px-4 sm:px-6 lg:px-8"
        >
          <div className="max-w-7xl mx-auto grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 sm:gap-4">
            <Link
              href="/menu"
              className="min-h-[56px] px-5 py-3.5 rounded-lg border border-[#E9E4DC] bg-[#F5F2EA] hover:bg-[#8C1D2C] hover:border-[#8C1D2C] hover:text-white text-[#141210] font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Thực đơn
            </Link>

            <button
              type="button"
              onClick={handleBooking}
              className="min-h-[56px] px-5 py-3.5 rounded-lg border border-[#8C1D2C] bg-[#8C1D2C] hover:bg-[#6F1623] text-white font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Đặt bàn
            </button>

            <Link
              href="/menu"
              className="min-h-[56px] px-5 py-3.5 rounded-lg border border-[#E9E4DC] bg-[#F5F2EA] hover:bg-[#8C1D2C] hover:border-[#8C1D2C] hover:text-white text-[#141210] font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Giao hàng &amp; Mang về
            </Link>

            <Link
              href="#featured"
              className="min-h-[56px] px-5 py-3.5 rounded-lg border border-[#E9E4DC] bg-[#F5F2EA] hover:bg-[#8C1D2C] hover:border-[#8C1D2C] hover:text-white text-[#141210] font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Thư viện ảnh
            </Link>
          </div>
        </section>

        {/* 4. Giới thiệu ngắn + Món nổi bật */}
        <AboutSection />
        <FeaturedDishes />

        {/* 5. Section #booking ("Đặt bàn nhanh qua Trợ lý AI Phố Cổ") */}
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

        {/* 6. Liên hệ + Bảng Giờ mở cửa (khớp doc/design/policy_faq.md, không bịa số) */}
        <section id="contact" className="py-16 px-4 sm:px-6 lg:px-8 max-w-7xl mx-auto border-t border-[#E9E4DC]">
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-8 lg:gap-12 items-start">
            {/* Cột Liên hệ & Tiện ích */}
            <div className="bg-white border border-[#E9E4DC] rounded-lg p-6 sm:p-8 space-y-6 shadow-xs">
              <div>
                <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#F5F2EA] text-xs font-semibold text-[#8C1D2C] mb-3">
                  Thông Tin Nhà Hàng
                </div>
                <h2 className="text-2xl sm:text-3xl font-bold text-[#141210] tracking-tight">
                  Liên hệ &amp; Địa chỉ
                </h2>
              </div>

              <div className="space-y-4 text-sm text-[#141210]">
                <div className="flex items-start gap-3">
                  <div className="p-2 rounded-lg bg-[#F5F2EA] text-[#8C1D2C] shrink-0">
                    <MapPin className="w-5 h-5" />
                  </div>
                  <div>
                    <p className="font-bold">Địa chỉ nhà hàng</p>
                    <p className="text-[#7A6A58] mt-0.5">12 Hàng Bè, Hoàn Kiếm, Hà Nội</p>
                  </div>
                </div>

                <div className="flex items-start gap-3">
                  <div className="p-2 rounded-lg bg-[#F5F2EA] text-[#8C1D2C] shrink-0">
                    <Clock className="w-5 h-5" />
                  </div>
                  <div>
                    <p className="font-bold">Chính sách đặt bàn &amp; giữ bàn</p>
                    <p className="text-[#7A6A58] mt-0.5">
                      Đặt bàn trước 30 phút (cọc 0 VND cho nhóm dưới 10 người). Giữ bàn tối đa 15 phút sau giờ hẹn. Đổi giờ hoặc hủy bàn miễn phí trước giờ hẹn ít nhất 30 phút qua Trợ lý AI.
                    </p>
                  </div>
                </div>

                <div className="flex items-start gap-3">
                  <div className="p-2 rounded-lg bg-[#F5F2EA] text-[#8C1D2C] shrink-0">
                    <Car className="w-5 h-5" />
                  </div>
                  <div>
                    <p className="font-bold">Chỗ để xe</p>
                    <p className="text-[#7A6A58] mt-0.5">
                      Xe máy đỗ miễn phí ngay trước cửa nhà hàng (có bảo vệ hỗ trợ). Bãi đỗ xe ô tô cách nhà hàng 50m có bảo vệ trông giữ an toàn.
                    </p>
                  </div>
                </div>

                <div className="flex items-start gap-3">
                  <div className="p-2 rounded-lg bg-[#F5F2EA] text-[#8C1D2C] shrink-0">
                    <Wifi className="w-5 h-5" />
                  </div>
                  <div>
                    <p className="font-bold">Tiện ích tại quán</p>
                    <p className="text-[#7A6A58] mt-0.5">
                      Wifi miễn phí tốc độ cao phủ sóng toàn bộ quán. Nhận đặt tiệc đoàn từ 10 đến 50 khách có không gian riêng.
                    </p>
                  </div>
                </div>
              </div>

              <div className="pt-2">
                <button
                  type="button"
                  onClick={handleBooking}
                  className="w-full sm:w-auto inline-flex items-center justify-center min-h-[48px] px-6 py-3 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-colors active:scale-[0.98]"
                >
                  Đặt bàn trực tuyến
                </button>
              </div>
            </div>

            {/* Cột Bảng Giờ mở cửa theo từng ngày trong tuần (1 cột giờ liền ca 10:00 – 22:30) */}
            <div className="bg-white border border-[#E9E4DC] rounded-lg p-6 sm:p-8 space-y-5 shadow-xs">
              <div>
                <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#F5F2EA] text-xs font-semibold text-[#8C1D2C] mb-3">
                  Phục Vụ Xuyên Suốt Cả Tuần
                </div>
                <h2 className="text-2xl sm:text-3xl font-bold text-[#141210] tracking-tight">
                  Giờ mở cửa
                </h2>
                <p className="text-sm text-[#7A6A58] mt-1">
                  Phục vụ liền ca mỗi ngày từ thứ Hai đến Chủ Nhật, kể cả cuối tuần và ngày lễ.
                </p>
              </div>

              <div className="overflow-x-auto">
                <table className="w-full text-sm text-left border-collapse">
                  <thead>
                    <tr className="border-b border-[#E9E4DC] text-[#7A6A58]">
                      <th scope="col" className="py-3 font-semibold">Ngày trong tuần</th>
                      <th scope="col" className="py-3 font-semibold text-right">Khung giờ phục vụ</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[#E9E4DC]/60">
                    {OPENING_HOURS.map((row) => (
                      <tr key={row.day} className="hover:bg-[#F5F2EA]/50 transition-colors">
                        <td className="py-3 font-medium text-[#141210]">{row.day}</td>
                        <td className="py-3 font-semibold text-[#8C1D2C] text-right ops-nums">
                          {row.hours}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        </section>
      </main>

      {/* 7. Guest Footer tối giản */}
      <GuestFooter />

      {/* AI Chat Widget (G1 Mock) */}
      <AiChatWidget />
    </div>
  );
}
