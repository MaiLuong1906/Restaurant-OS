'use client';

import * as React from 'react';
import Link from 'next/link';
import localFont from 'next/font/local';
import { MapPin, Clock, Car, Wifi, Phone } from 'lucide-react';
import { HomeHero } from '@/components/guest/HomeHero';
import { FeaturedDishes } from '@/components/guest/FeaturedDishes';
import { AboutSection } from '@/components/guest/AboutSection';
import { GuestFooter, SocialIconRow } from '@/components/guest/GuestFooter';
import { AiChatWidget } from '@/components/guest/AiChatWidget';
import { HomepageBgStack } from '@/components/guest/HomepageBgStack';
import { HomepageAtmosphere } from '@/components/guest/HomepageAtmosphere';
import { RevealSection } from '@/components/guest/RevealSection';
import { TiltCard } from '@/components/guest/TiltCard';
import { FALLBACK_DISH_IMAGE } from '@/lib/customer-menu-data';

const interTight = localFont({
  src: [
    { path: './fonts/inter-tight-400-normal.ttf', weight: '400', style: 'normal' },
    { path: './fonts/inter-tight-500-normal.ttf', weight: '500', style: 'normal' },
    { path: './fonts/inter-tight-600-normal.ttf', weight: '600', style: 'normal' },
    { path: './fonts/inter-tight-700-normal.ttf', weight: '700', style: 'normal' },
  ],
  display: 'swap',
  fallback: ['Inter', 'system-ui', 'sans-serif'],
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

const EXPLORE_FEED_ITEMS = [
  {
    id: 'feed-1',
    image: '/images/hero-vietnamese-feast.jpg',
    caption: 'Mâm cỗ sum vầy đậm đà phong vị Hà Thành xưa giữa lòng phố cổ.',
  },
  {
    id: 'feed-2',
    image: '/images/dishes/d1.jpg',
    caption: 'Nem rán Phố Cổ vỏ giòn rụm, nhân thịt mộc nhĩ nấm hương truyền thống.',
  },
  {
    id: 'feed-3',
    image: '/images/dishes/d2.jpg',
    caption: 'Gỏi ngó sen tôm thịt thanh mát, điểm chút đậu phộng rang thơm bùi.',
  },
  {
    id: 'feed-4',
    image: '/images/dishes/d3.jpg',
    caption: 'Nước dùng phở ninh xương suốt nhiều giờ giữ trọn vị ngọt thanh tự nhiên.',
  },
  {
    id: 'feed-5',
    image: '/images/dishes/d4.jpg',
    caption: 'Hương khói than hoa quyện cùng gia vị ướp gia truyền dậy mùi thơm.',
  },
  {
    id: 'feed-6',
    image: '/images/dishes/d5.jpg',
    caption: 'Nồi lẩu riêu cua đồng bắp bò ấm nồng cho những buổi tối quây quần.',
  },
  {
    id: 'feed-7',
    image: '/images/dishes/d6.jpg',
    caption: 'Trà sen long nhãn thanh tao, dư vị ngọt dịu sau bữa ăn.',
  },
  {
    id: 'feed-8',
    image: '/images/dishes/d7.jpg',
    caption: 'Tráng miệng chè truyền thống mát lành, khép lại trọn vẹn trải nghiệm ẩm thực.',
  },
];

export default function GuestHomePage() {
  const [mobileMenuOpen, setMobileMenuOpen] = React.useState(false);
  const [headerGlass, setHeaderGlass] = React.useState(false);
  const [headerHidden, setHeaderHidden] = React.useState(false);
  const lastScrollY = React.useRef(0);

  React.useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      setHeaderGlass(y > 40);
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
  }, []);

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
    if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('phoco:open-booking'));
    }
  };

  const navLinks = [
    { label: 'Trang chủ', href: '#top' },
    { label: 'Thực đơn', href: '/menu' },
    { label: 'Khám phá', href: '#kham-pha' },
    { label: 'Đánh giá', href: '#kham-pha' },
    { label: 'Liên hệ', href: '#contact' },
  ];

  return (
    <div
      style={{ fontFamily: `${interTight.style.fontFamily}, "Inter Tight", var(--font-sans), sans-serif` }}
      className={`${interTight.className} relative min-h-screen bg-transparent text-[#F5F2EA] antialiased selection:bg-[#8C1D2C] selection:text-white`}
    >
      <HomepageBgStack />
      <HomepageAtmosphere />

      {/* 1. Top Navbar (transparent -> dark glass >40px -> hide on scroll down >400px) */}
      <header
        className={`site-header fixed top-0 left-0 right-0 z-50 transition-[transform,background-color,border-color] duration-300 ease-out motion-reduce:transition-none ${
          headerHidden && !mobileMenuOpen ? '-translate-y-full' : 'translate-y-0'
        } ${
          headerGlass && !mobileMenuOpen
            ? 'bg-[#140c09]/55 backdrop-blur-md saturate-130 border-b border-[#f5f2ea]/15'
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
                className="min-h-[48px] px-3.5 rounded-lg inline-flex items-center justify-center text-sm font-semibold text-[#F5F2EA] hover:bg-[#F5F2EA]/15 transition-colors"
              >
                {item.label}
              </Link>
            ))}
          </nav>

          {/* Right Actions (Desktop): Social Icons + Login + Book Table Button */}
          <div className="hidden md:flex items-center gap-3">
            <SocialIconRow className="gap-1" />
            <Link
              href="/login"
              className="inline-flex items-center justify-center min-h-[48px] px-4 py-2.5 rounded-lg border border-[#F5F2EA]/25 bg-[#F5F2EA]/10 hover:bg-[#F5F2EA]/20 text-[#F5F2EA] text-sm font-semibold backdrop-blur-sm transition-colors"
            >
              Đăng nhập
            </Link>
            <button
              type="button"
              onClick={handleBooking}
              className="btn-book inline-flex items-center justify-center min-h-[48px] px-5 py-2.5 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-[opacity,background-color,transform] active:scale-[0.98] shadow-xs"
            >
              Đặt bàn
            </button>
          </div>

          {/* Mobile Actions */}
          <div className="flex md:hidden items-center gap-2">
            <button
              type="button"
              onClick={handleBooking}
              className="btn-book inline-flex items-center justify-center min-h-[48px] px-4 py-2 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-xs font-semibold transition-[opacity,background-color,transform] active:scale-[0.98]"
            >
              Đặt bàn
            </button>
            <button
              type="button"
              onClick={() => setMobileMenuOpen((prev) => !prev)}
              aria-label={mobileMenuOpen ? 'Đóng menu điều hướng' : 'Mở menu điều hướng'}
              aria-expanded={mobileMenuOpen}
              className="relative z-50 min-h-[48px] min-w-[48px] inline-flex flex-col items-center justify-center gap-[6px] p-2.5 rounded-lg text-[#F5F2EA] hover:bg-[#F5F2EA]/15 transition-colors"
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
              className={`font-bold leading-tight text-[#F5F2EA] hover:text-[#f0a9a0] py-1.5 transition-[opacity,transform] duration-500 ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:transition-none ${
                mobileMenuOpen ? 'opacity-100 translate-y-0' : 'opacity-0 translate-y-4'
              }`}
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
            className="w-full flex items-center justify-center min-h-[52px] px-6 py-3 rounded-xl bg-[#8C1D2C] hover:bg-[#6F1623] text-[#F5F2EA] text-base font-semibold active:scale-[0.98]"
          >
            Đặt bàn
          </button>
        </div>
      </div>

      {/* Main Content */}
      <main className="relative z-10">
        {/* 2. Hero */}
        <HomeHero onBookTable={handleBooking} />

        {/* 3. Link nhanh: Thực đơn | Đặt bàn | Khám phá */}
        <section
          aria-label="Liên kết nhanh"
          data-bg-section="quick"
          className="relative overflow-hidden bg-transparent py-6 px-4 sm:px-6 lg:px-8"
        >
          <div className="relative z-10 max-w-7xl mx-auto grid grid-cols-1 sm:grid-cols-3 gap-3 sm:gap-4">
            <Link
              href="/menu"
              className="glass-btn min-h-[56px] px-5 py-3.5 rounded-xl text-[#F5F2EA] font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Thực đơn
            </Link>

            <button
              type="button"
              onClick={handleBooking}
              className="min-h-[56px] px-5 py-3.5 rounded-xl border border-[#8C1D2C] bg-[#8C1D2C] hover:bg-[#6F1623] text-white font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Đặt bàn
            </button>

            <Link
              href="#kham-pha"
              className="glass-btn min-h-[56px] px-5 py-3.5 rounded-xl text-[#F5F2EA] font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Khám phá
            </Link>
          </div>
        </section>

        {/* 4. Giới thiệu ngắn + Món nổi bật */}
        <AboutSection />
        <FeaturedDishes />

        {/* 5. Section "Khám phá" (#kham-pha) */}
        <section
          id="kham-pha"
          data-bg-section="kham-pha"
          className="section-exit relative overflow-hidden py-16 px-4 sm:px-6 lg:px-8 bg-transparent text-[#F5F2EA]"
        >
          <div className="relative z-10 max-w-7xl mx-auto">
            <div className="text-center max-w-2xl mx-auto mb-10 title-scrim">
              <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C] text-xs font-semibold text-[#F5F2EA] mb-3">
                Khám Phá Không Gian &amp; Hương Vị
              </div>
              <h2 className="text-2xl sm:text-3xl font-bold text-white tracking-tight">
                Theo chân Phố Cổ
              </h2>
              <p className="mt-2 text-sm text-[#f6efe6]/85">
                Những khoảnh khắc ấm cúng và hương vị truyền thống được chăm chút mỗi ngày tại gian bếp Phố Cổ.
              </p>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5">
              {EXPLORE_FEED_ITEMS.map((item, idx) => (
                <RevealSection key={item.id} delayMs={idx * 110}>
                  <TiltCard className="glass-panel overflow-hidden flex flex-col h-full">
                    <figure className="flex flex-col h-full">
                      <div className="relative aspect-square w-full bg-[#140d0a]/40 overflow-hidden">
                        {/* eslint-disable-next-line @next/next/no-img-element */}
                        <img
                          src={item.image}
                          alt={item.caption}
                          className="w-full h-full object-cover"
                          loading="lazy"
                          onError={(e) => {
                            const img = e.currentTarget;
                            if (img.src !== FALLBACK_DISH_IMAGE) {
                              img.src = FALLBACK_DISH_IMAGE;
                            }
                          }}
                        />
                      </div>
                      <figcaption className="p-3.5 text-xs text-[#f6efe6]/78 leading-relaxed">
                        {item.caption}
                      </figcaption>
                    </figure>
                  </TiltCard>
                </RevealSection>
              ))}
            </div>
          </div>
        </section>

        {/* 6. Section #booking ("Đặt bàn nhanh qua Trợ lý AI Phố Cổ") */}
        <section id="booking" data-bg-section="booking" className="section-exit relative overflow-hidden py-16 px-4 sm:px-6 lg:px-8 bg-transparent text-[#F5F2EA]">
          <div className="relative z-10 max-w-7xl mx-auto">
            <RevealSection>
              <div className="glass-panel p-6 sm:p-10 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-6">
                <div className="space-y-3 max-w-2xl">
                  <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C] text-xs font-semibold text-[#F5F2EA]">
                    Đặt Bàn Trực Tuyến
                  </div>
                  <h2 className="text-2xl sm:text-3xl font-bold text-white tracking-tight">
                    Đặt bàn nhanh qua Trợ lý AI Phố Cổ
                  </h2>
                  <p className="text-sm sm:text-base text-[#f6efe6]/78 leading-relaxed">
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
                    className="glass-btn inline-flex items-center justify-center min-h-[48px] px-6 py-3 rounded-lg text-[#F5F2EA] text-sm font-semibold transition-colors active:scale-[0.98]"
                  >
                    Xem thực đơn
                  </Link>
                </div>
              </div>
            </RevealSection>
          </div>
        </section>

        {/* 7. Liên hệ + Bảng Giờ mở cửa (12 Hàng Bè, 0979880454, 10:00–22:30) */}
        <section id="contact" data-bg-section="contact" className="section-exit relative overflow-hidden py-16 px-4 sm:px-6 lg:px-8 bg-transparent">
          <div className="relative z-10 max-w-7xl mx-auto">
            <RevealSection>
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-8 lg:gap-12 items-start">
                {/* Cột Liên hệ & Tiện ích (kem ấm trong suốt thay trắng thuần) */}
                <div className="bg-[#faf3ea]/90 backdrop-blur-md border border-[#E9E4DC]/80 rounded-[20px] p-6 sm:p-8 space-y-6 shadow-lg text-[#141210]">
                  <div>
                    <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C]/10 text-xs font-semibold text-[#8C1D2C] mb-3">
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
                        <p className="text-[#5a4c3e] mt-0.5">12 Hàng Bè, Hoàn Kiếm, Hà Nội</p>
                      </div>
                    </div>

                    <div className="flex items-start gap-3">
                      <div className="p-2 rounded-lg bg-[#F5F2EA] text-[#8C1D2C] shrink-0">
                        <Phone className="w-5 h-5" />
                      </div>
                      <div>
                        <p className="font-bold">Hotline đặt bàn</p>
                        <p className="text-[#5a4c3e] mt-0.5 ops-nums">0979880454</p>
                      </div>
                    </div>

                    <div className="flex items-start gap-3">
                      <div className="p-2 rounded-lg bg-[#F5F2EA] text-[#8C1D2C] shrink-0">
                        <Clock className="w-5 h-5" />
                      </div>
                      <div>
                        <p className="font-bold">Chính sách đặt bàn &amp; giữ bàn</p>
                        <p className="text-[#5a4c3e] mt-0.5">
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
                        <p className="text-[#5a4c3e] mt-0.5">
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
                        <p className="text-[#5a4c3e] mt-0.5">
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

                {/* Cột Bảng Giờ mở cửa (kem ấm trong suốt) */}
                <div className="bg-[#faf3ea]/90 backdrop-blur-md border border-[#E9E4DC]/80 rounded-[20px] p-6 sm:p-8 space-y-5 shadow-lg text-[#141210]">
                  <div>
                    <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C]/10 text-xs font-semibold text-[#8C1D2C] mb-3">
                      Phục Vụ Xuyên Suốt Cả Tuần
                    </div>
                    <h2 className="text-2xl sm:text-3xl font-bold text-[#141210] tracking-tight">
                      Giờ mở cửa
                    </h2>
                    <p className="text-sm text-[#5a4c3e] mt-1">
                      Phục vụ liền ca mỗi ngày từ thứ Hai đến Chủ Nhật, kể cả cuối tuần và ngày lễ.
                    </p>
                  </div>

                  <div className="overflow-x-auto">
                    <table className="w-full text-sm text-left border-collapse">
                      <thead>
                        <tr className="border-b border-[#141210]/15 text-[#5a4c3e]">
                          <th scope="col" className="py-3 font-semibold">Ngày trong tuần</th>
                          <th scope="col" className="py-3 font-semibold text-right">Khung giờ phục vụ</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-[#141210]/10">
                        {OPENING_HOURS.map((row) => (
                          <tr key={row.day} className="hover:bg-[#141210]/5 transition-colors">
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
            </RevealSection>
          </div>
        </section>
      </main>

      {/* 8. Guest Footer */}
      <GuestFooter />

      {/* AI Chat Widget */}
      <AiChatWidget />
    </div>
  );
}
