'use client';

import * as React from 'react';
import Link from 'next/link';
import localFont from 'next/font/local';
import { Menu, X, MapPin, Clock, Car, Wifi, Quote, Newspaper } from 'lucide-react';
import { HomeHero } from '@/components/guest/HomeHero';
import { FeaturedDishes } from '@/components/guest/FeaturedDishes';
import { AboutSection } from '@/components/guest/AboutSection';
import { GuestFooter, SocialIconRow } from '@/components/guest/GuestFooter';
import { AiChatWidget } from '@/components/guest/AiChatWidget';
import { HomepageSectionBg } from '@/components/guest/HomepageSectionBg';
import { RevealSection } from '@/components/guest/RevealSection';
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

const MOCK_RECENT_PRESS = [
  'The Times Feature',
  'Curry Culture — British Curry Awards',
  'The Telegraph Review',
  'Forbes Feature',
];

export default function GuestHomePage() {
  const [mobileMenuOpen, setMobileMenuOpen] = React.useState(false);

  const handleBooking = () => {
    setMobileMenuOpen(false);
    if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('phoco:open-booking'));
    }
  };

  // 1. Nav: Trang chủ | Thực đơn | Khám phá | Đánh giá | Liên hệ (+ nút "Đặt bàn" thật, ≥48px)
  const navLinks = [
    { label: 'Trang chủ', href: '#top' },
    { label: 'Thực đơn', href: '/menu' },
    { label: 'Khám phá', href: '#kham-pha' },
    { label: 'Đánh giá', href: '#danh-gia' },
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

        {/* 3. Link nhanh (1 hàng, 4 ô nút thật): Thực đơn | Đặt bàn | Giao hàng & Mang về | Khám phá */}
        <section
          aria-label="Liên kết nhanh"
          className="relative overflow-hidden bg-[#141210] border-b border-[#E9E4DC] py-6 px-4 sm:px-6 lg:px-8"
        >
          <HomepageSectionBg
            desktopSrc="/images/homepage/desktop-02-noi-that-hoi-an-sense.png"
            desktopAlt="Không gian Phố Cổ"
            mobileSharpSrc="/images/homepage/mobile-01-hang-den-long.png"
            mobileBlurSrc="/images/homepage/mobile-02-cau-den-long-dem.png"
            mobileAlt="Hàng đèn lồng Phố Cổ"
          />
          <div className="relative z-10 max-w-7xl mx-auto grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 sm:gap-4">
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
              href="#kham-pha"
              className="min-h-[56px] px-5 py-3.5 rounded-lg border border-[#E9E4DC] bg-[#F5F2EA] hover:bg-[#8C1D2C] hover:border-[#8C1D2C] hover:text-white text-[#141210] font-bold text-sm tracking-wide flex items-center justify-center text-center transition-colors active:scale-[0.98]"
            >
              Khám phá
            </Link>
          </div>
        </section>

        {/* 4. Giới thiệu ngắn + Món nổi bật */}
        <AboutSection />
        <FeaturedDishes />

        {/* 5. Section "Khám phá" (#kham-pha) — theo file Gallery mẫu */}
        <section
          id="kham-pha"
          className="relative overflow-hidden py-16 px-4 sm:px-6 lg:px-8 border-t border-[#E9E4DC] bg-[#F5F2EA] text-[#F5F2EA]"
        >
          <HomepageSectionBg
            desktopSrc="/images/homepage/desktop-02-noi-that-hoi-an-sense.png"
            desktopAlt="Không gian nội thất Phố Cổ"
            mobileSharpSrc="/images/homepage/mobile-01-hang-den-long.png"
            mobileBlurSrc="/images/homepage/mobile-02-cau-den-long-dem.png"
            mobileAlt="Cầu đèn lồng đêm Phố Cổ"
          />
          <div className="relative z-10 max-w-7xl mx-auto">
          <RevealSection>
          <div className="text-center max-w-2xl mx-auto mb-10">
            <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C] text-xs font-semibold text-[#F5F2EA] mb-3">
              Khám Phá Không Gian &amp; Hương Vị
            </div>
            <h2 className="text-2xl sm:text-3xl font-bold text-[#F5F2EA] tracking-tight">
              Theo chân Phố Cổ
            </h2>
            <p className="mt-2 text-sm text-[#F5F2EA]/85">
              Những khoảnh khắc ấm cúng và hương vị truyền thống được chăm chút mỗi ngày tại gian bếp Phố Cổ.
            </p>
          </div>

          {/* Lưới ảnh dạng feed (2 cột mobile, 4 cột desktop) kèm caption ngắn tiếng Việt */}
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5">
            {EXPLORE_FEED_ITEMS.map((item) => (
              <figure
                key={item.id}
                className="bg-white border border-[#E9E4DC] rounded-lg overflow-hidden flex flex-col shadow-xs transition-shadow hover:shadow-md"
              >
                <div className="relative aspect-square w-full bg-[#E9E4DC]/40 overflow-hidden">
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
                <figcaption className="p-3.5 text-xs text-[#7A6A58] leading-relaxed">
                  {item.caption}
                </figcaption>
              </figure>
            ))}
          </div>
          </RevealSection>
          </div>
        </section>

        {/* 6. Section "Đánh giá" (#danh-gia) — theo file Reviews mẫu */}
        <section
          id="danh-gia"
          className="relative overflow-hidden py-16 px-4 sm:px-6 lg:px-8 border-t border-[#E9E4DC] bg-[#F5F2EA] text-[#F5F2EA]"
        >
          <HomepageSectionBg
            desktopSrc="/images/homepage/desktop-03-khong-gian-bep.png"
            desktopAlt="Không gian bếp Phố Cổ"
            mobileSharpSrc="/images/homepage/mobile-01-hang-den-long.png"
            mobileBlurSrc="/images/homepage/mobile-02-cau-den-long-dem.png"
            mobileAlt="Hàng đèn lồng Phố Cổ"
          />
          <div className="relative z-10 max-w-7xl mx-auto">
          <RevealSection>
          {/* 6.1. Tiêu đề "Câu chuyện ẩm thực" + 1 câu ngắn */}
          <div className="text-center max-w-2xl mx-auto mb-12">
            <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C] text-xs font-semibold text-[#F5F2EA] mb-3">
              Đánh Giá &amp; Dấu Ấn
            </div>
            <h2 className="text-2xl sm:text-3xl font-bold text-[#F5F2EA] tracking-tight">
              Câu chuyện ẩm thực
            </h2>
            <p className="mt-2 text-sm sm:text-base text-[#F5F2EA]/85">
              Gìn giữ và nâng tầm hương vị truyền thống Hà Thành cho thực khách bốn phương qua hơn ba thập kỷ.
            </p>
          </div>

          <div className="grid grid-cols-1 lg:grid-cols-2 gap-8 lg:gap-12 items-stretch">
            {/* 6.2. Khối quote Bếp trưởng (MOCK) */}
            {/* MOCK — thay bằng chia sẻ và tiểu sử thật của Bếp trưởng Phố Cổ */}
            <div className="bg-white border border-[#E9E4DC] rounded-lg p-6 sm:p-8 flex flex-col justify-between space-y-6 shadow-xs">
              <div className="space-y-4">
                <div className="inline-flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-[#8C1D2C]">
                  <Quote className="w-4 h-4" />
                  <span>Bếp trưởng Phố Cổ</span>
                </div>
                <blockquote className="text-sm sm:text-base text-[#141210] leading-relaxed font-medium">
                  &ldquo;Phố Cổ tọa lạc giữa không gian ấm cúng, mộc mạc và hiếu khách. Điểm làm nên dấu ấn riêng của nhà hàng chính là những món ăn truyền thống được chế biến tỉ mỉ từ bếp than hoa và nồi nước dùng ninh chậm suốt nhiều giờ, mang đến trải nghiệm ẩm thực Bắc Bộ nguyên bản cho mọi thực khách.&rdquo;
                </blockquote>
                <p className="text-xs sm:text-sm text-[#7A6A58] leading-relaxed">
                  Đội ngũ đầu bếp của chúng tôi đã đưa những thức quà phố cổ Hà Nội vào thực đơn chuẩn vị từ những ngày đầu thành lập.
                </p>
              </div>

              <div className="pt-4 border-t border-[#E9E4DC]/60 space-y-1">
                <h3 className="text-sm font-bold text-[#141210]">Bếp trưởng Phố Cổ</h3>
                <p className="text-xs text-[#7A6A58] leading-relaxed">
                  Gắn bó cùng gian bếp Phố Cổ với gần 30 năm kinh nghiệm gìn giữ và sáng tạo ẩm thực truyền thống Việt Nam.
                </p>
              </div>
            </div>

            {/* 6.3. Mục "Báo chí nói về chúng tôi" + 2 nút CTA */}
            {/* MOCK — thay bằng báo/đánh giá thật của Phố Cổ */}
            <div className="bg-white border border-[#E9E4DC] rounded-lg p-6 sm:p-8 flex flex-col justify-between space-y-6 shadow-xs">
              <div className="space-y-4">
                <div className="inline-flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-[#8C1D2C]">
                  <Newspaper className="w-4 h-4" />
                  <span>Báo chí nói về chúng tôi</span>
                </div>
                <h3 className="text-lg sm:text-xl font-bold text-[#141210]">
                  Góc nhìn từ báo chí &amp; thực khách
                </h3>
                <ul className="divide-y divide-[#E9E4DC]/60 border-t border-b border-[#E9E4DC]">
                  {MOCK_RECENT_PRESS.map((pressItem) => (
                    <li
                      key={pressItem}
                      className="py-3.5 flex items-center justify-between text-sm font-semibold text-[#141210]"
                    >
                      <span>{pressItem}</span>
                      <span className="text-xs font-medium text-[#7A6A58]">Điểm tin ẩm thực</span>
                    </li>
                  ))}
                </ul>
              </div>

              {/* 6.4. 2 nút: "Để lại đánh giá" (link "#" mock) + "Đặt bàn" (mở widget AI) */}
              <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-3 pt-2">
                <a
                  href="#"
                  className="inline-flex items-center justify-center min-h-[48px] px-6 py-3 rounded-lg border-2 border-[#8C1D2C] bg-transparent text-[#8C1D2C] hover:bg-[#8C1D2C] hover:text-white text-sm font-semibold transition-colors active:scale-[0.98]"
                >
                  Để lại đánh giá
                </a>
                <button
                  type="button"
                  onClick={handleBooking}
                  className="inline-flex items-center justify-center min-h-[48px] px-6 py-3 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white text-sm font-semibold transition-colors active:scale-[0.98] shadow-xs"
                >
                  Đặt bàn
                </button>
              </div>
            </div>
          </div>
          </RevealSection>
          </div>
        </section>

        {/* 7. Section #booking ("Đặt bàn nhanh qua Trợ lý AI Phố Cổ") */}
        <section id="booking" className="relative overflow-hidden py-16 px-4 sm:px-6 lg:px-8 border-t border-[#E9E4DC] bg-[#F5F2EA] text-[#F5F2EA]">
          <HomepageSectionBg
            desktopSrc="/images/homepage/desktop-04-song-hoai-den-hoa-dang.png"
            desktopAlt="Sông Hoài đèn hoa đăng"
            mobileSharpSrc="/images/homepage/mobile-01-hang-den-long.png"
            mobileBlurSrc="/images/homepage/mobile-02-cau-den-long-dem.png"
            mobileAlt="Hàng đèn lồng Phố Cổ"
          />
          <div className="relative z-10 max-w-7xl mx-auto">
          <RevealSection>
          <div className="rounded-lg bg-[#141210]/70 backdrop-blur-sm border border-[#F5F2EA]/20 p-6 sm:p-10 flex flex-col lg:flex-row lg:items-center lg:justify-between gap-6 shadow-xs">
            <div className="space-y-3 max-w-2xl">
              <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C] text-xs font-semibold text-[#F5F2EA]">
                Đặt Bàn Trực Tuyến
              </div>
              <h2 className="text-2xl sm:text-3xl font-bold text-[#F5F2EA] tracking-tight">
                Đặt bàn nhanh qua Trợ lý AI Phố Cổ
              </h2>
              <p className="text-sm sm:text-base text-[#F5F2EA]/85 leading-relaxed">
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
          </RevealSection>
          </div>
        </section>

        {/* 8. Liên hệ + Bảng Giờ mở cửa (khớp doc/design/policy_faq.md, không bịa số) */}
        <section id="contact" className="relative overflow-hidden py-16 px-4 sm:px-6 lg:px-8 border-t border-[#E9E4DC] bg-[#F5F2EA]">
          <HomepageSectionBg
            desktopSrc="/images/homepage/desktop-05-pho-den-long-chieu.png"
            desktopAlt="Phố đèn lồng chiều Phố Cổ"
            mobileSharpSrc="/images/homepage/mobile-01-hang-den-long.png"
            mobileBlurSrc="/images/homepage/mobile-02-cau-den-long-dem.png"
            mobileAlt="Hàng đèn lồng Phố Cổ"
          />
          <div className="relative z-10 max-w-7xl mx-auto">
          <RevealSection>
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
          </RevealSection>
          </div>
        </section>
      </main>

      {/* 9. Guest Footer 3 cột mock */}
      <GuestFooter />

      {/* AI Chat Widget (G1 Mock) */}
      <AiChatWidget />
    </div>
  );
}
