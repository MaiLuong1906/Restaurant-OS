'use client';

import * as React from 'react';
import Link from 'next/link';
import { MaskRevealText } from './MaskRevealText';

interface HomeHeroProps {
  onBookTable?: () => void;
}

export function HomeHero({ onBookTable }: HomeHeroProps) {
  const [barsRetracted, setBarsRetracted] = React.useState(false);

  React.useEffect(() => {
    const id = window.requestAnimationFrame(() => setBarsRetracted(true));
    return () => window.cancelAnimationFrame(id);
  }, []);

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
      data-bg-section="top"
      className="section-exit relative min-h-[100svh] w-full flex flex-col justify-center items-center text-center px-4 pt-20 pb-12 bg-transparent text-white overflow-hidden"
    >
      {/* Opening Cinema Letterbox Bars (12vh -> retract in 1.6s) */}
      <div
        aria-hidden="true"
        className={`fixed top-0 left-0 right-0 h-[12vh] bg-[#0b0705] z-40 pointer-events-none transition-transform duration-[1600ms] ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:hidden ${
          barsRetracted ? '-translate-y-full' : 'translate-y-0'
        }`}
      />
      <div
        aria-hidden="true"
        className={`fixed bottom-0 left-0 right-0 h-[12vh] bg-[#0b0705] z-40 pointer-events-none transition-transform duration-[1600ms] ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:hidden ${
          barsRetracted ? 'translate-y-full' : 'translate-y-0'
        }`}
      />

      {/* Hero Center Content: Restaurant Name + Short Badge + CTAs */}
      <div className="relative z-10 max-w-3xl mx-auto flex flex-col items-center space-y-6 title-scrim">
        <div className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full border border-[#ffebd7]/25 bg-[#160d0a]/60 backdrop-blur-xs text-xs font-semibold uppercase tracking-widest text-[#F5F2EA]">
          <span className="w-1.5 h-1.5 rounded-full bg-[#8C1D2C]" />
          Ẩm Thực Truyền Thống Hà Nội
        </div>

        <MaskRevealText
          text="Phố Cổ"
          as="h1"
          className="text-5xl sm:text-6xl md:text-7xl font-extrabold tracking-tight text-white drop-shadow-sm"
        />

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
            className="glass-btn w-full sm:w-auto inline-flex items-center justify-center min-h-[48px] px-8 py-3 rounded-lg text-[#F5F2EA] font-semibold text-sm transition-colors active:scale-[0.98]"
          >
            Xem thực đơn
          </Link>
        </div>
      </div>
    </section>
  );
}
