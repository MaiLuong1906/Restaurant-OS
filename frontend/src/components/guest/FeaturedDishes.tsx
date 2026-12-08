'use client';

import * as React from 'react';
import Link from 'next/link';
import { PHO_CO_DISHES, FALLBACK_DISH_IMAGE, CustomerDish } from '@/lib/customer-menu-data';
import { RevealSection } from './RevealSection';
import { TiltCard } from './TiltCard';

const LOCAL_DISH_IMAGES: Record<string, string> = {
  'dish-goi-ngo-sen': '/images/dishes/d2.jpg',
  'dish-nem-ran': '/images/dishes/d1.jpg',
  'dish-pho-cuon': '/images/dishes/d3.jpg',
  'dish-bun-cha': '/images/dishes/d4.jpg',
};

function DishCard({ dish }: { dish: CustomerDish }) {
  const initialImg = LOCAL_DISH_IMAGES[dish.id] || '/images/dishes/d1.jpg';
  const [imgSrc, setImgSrc] = React.useState<string>(initialImg);
  const [hasFallback, setHasFallback] = React.useState(false);

  const handleImageError = () => {
    if (!hasFallback) {
      setHasFallback(true);
      setImgSrc(FALLBACK_DISH_IMAGE);
    }
  };

  return (
    <TiltCard className="glass-panel overflow-hidden flex flex-col h-full">
      {/* Dish Image */}
      <div className="relative aspect-4/3 w-full bg-[#140d0a]/40 overflow-hidden">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img
          src={imgSrc}
          alt={dish.name}
          onError={handleImageError}
          className="w-full h-full object-cover"
          loading="lazy"
        />
        {dish.badge && (
          <span className="absolute top-2.5 left-2.5 px-2.5 py-1 rounded bg-[#8C1D2C] text-[#F5F2EA] text-xs font-semibold shadow-xs">
            {dish.badge}
          </span>
        )}
      </div>

      {/* Dish Body — no prices on homepage */}
      <div className="p-4 flex-1 flex flex-col justify-between">
        <div>
          <h3 className="text-base font-bold text-white line-clamp-1">{dish.name}</h3>
          <p className="mt-1 text-xs text-[#f6efe6]/78 line-clamp-2 leading-relaxed">
            {dish.description}
          </p>
        </div>

        <div className="mt-4 pt-3 border-t border-[#ffebd7]/15 flex items-center justify-end">
          <Link
            href="/menu"
            className="glass-btn inline-flex items-center justify-center min-h-[44px] px-4 py-2 rounded-lg text-xs font-semibold text-[#F5F2EA] transition-colors active:scale-[0.98]"
          >
            Xem món
          </Link>
        </div>
      </div>
    </TiltCard>
  );
}

export function FeaturedDishes() {
  const featuredIds = ['dish-goi-ngo-sen', 'dish-nem-ran', 'dish-pho-cuon', 'dish-bun-cha'];
  const dishes = PHO_CO_DISHES.filter((d) => featuredIds.includes(d.id));

  return (
    <section id="featured" data-bg-section="featured" className="section-exit relative overflow-hidden py-16 bg-transparent text-[#F5F2EA]">
      <div className="relative z-10 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
        <div className="text-center max-w-2xl mx-auto mb-10 title-scrim">
          <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-[#8C1D2C] text-xs font-semibold text-[#F5F2EA] mb-3">
            Tinh Hoa Thực Đơn Phố Cổ
          </div>
          <h2 className="text-2xl sm:text-3xl font-bold text-white tracking-tight">
            Món Nổi Bật
          </h2>
          <p className="mt-2 text-sm text-[#f6efe6]/85">
            Những hương vị gia truyền trứ danh được thực khách yêu thích nhất tại Phố Cổ.
          </p>
        </div>

        {/* Grid: 1 col on mobile 390px, 2 on tablet, 4 on desktop 1440px */}
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-6">
          {dishes.map((dish, idx) => (
            <RevealSection key={dish.id} delayMs={idx * 110}>
              <DishCard dish={dish} />
            </RevealSection>
          ))}
        </div>

        {/* Section Footer CTA */}
        <div className="mt-10 text-center">
          <Link
            href="/menu"
            className="glass-btn inline-flex items-center justify-center min-h-[48px] px-8 py-3 rounded-lg text-[#F5F2EA] text-sm font-semibold transition-colors active:scale-[0.98]"
          >
            Xem toàn bộ thực đơn
          </Link>
        </div>
      </div>
    </section>
  );
}
