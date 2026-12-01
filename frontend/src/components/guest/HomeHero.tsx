'use client';

import * as React from 'react';
import Link from 'next/link';

interface HomeHeroProps {
  onBookTable?: () => void;
}

export function HomeHero({ onBookTable }: HomeHeroProps) {
  const handleBooking = () => {
    if (onBookTable) {
      onBookTable();
    } else if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('phoco:open-booking'));
    }
  };

  return (
    <section
      id="top"
      className="relative min-h-[100svh] w-full flex flex-col justify-center items-center text-center px-4 pt-20 pb-12 bg-[#141210] text-white overflow-hidden"
    >
      {/* Full-bleed Dish / Feast Background Image */}
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img
        src="/images/hero-vietnamese-feast.jpg"
        alt="Ẩm thực truyền thống Hà Nội tại Phố Cổ"
        className="absolute inset-0 w-full h-full object-cover object-center"
        fetchPriority="high"
      />

      {/* Dark Overlay for Contrast */}
      <div
        className="absolute inset-0 bg-[#141210]/50 pointer-events-none"
        aria-hidden="true"
      />

      {/* Hero Center Content: Restaurant Name + Short Badge + CTAs */}
      <div className="relative z-10 max-w-3xl mx-auto flex flex-col items-center space-y-6">
        <div className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full border border-white/25 bg-[#141210]/60 backdrop-blur-xs text-xs font-semibold uppercase tracking-widest text-[#F5F2EA]">
          <span className="w-1.5 h-1.5 rounded-full bg-[#8C1D2C]" />
          Ẩm Thực Truyền Thống Hà Nội
        </div>

        <h1 className="text-5xl sm:text-6xl md:text-7xl font-extrabold tracking-tight text-white drop-shadow-sm">
          Phố Cổ
        </h1>

        {/* Action CTAs */}
        <div className="flex flex-col sm:flex-row items-center gap-3 pt-2 w-full sm:w-auto">
          <button
            type="button"
            onClick={handleBooking}
            className="w-full sm:w-auto inline-flex items-center justify-center min-h-[48px] px-8 py-3 rounded-lg bg-[#8C1D2C] hover:bg-[#6F1623] text-white font-semibold text-sm transition-colors active:scale-[0.98] shadow-md"
          >
            Đặt bàn
          </button>

          <Link
            href="/menu"
            className="w-full sm:w-auto inline-flex items-center justify-center min-h-[48px] px-8 py-3 rounded-lg border border-white/80 bg-white/10 hover:bg-white hover:text-[#141210] text-white font-semibold text-sm transition-colors active:scale-[0.98] backdrop-blur-xs"
          >
            Xem thực đơn
          </Link>
        </div>
      </div>
    </section>
  );
}
