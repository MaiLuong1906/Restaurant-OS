'use client';

import * as React from 'react';
import { FALLBACK_DISH_IMAGE, type CustomerDish } from '../../../lib/customer-menu-data';
import { formatVnd } from '../../../lib/formatMoney';

interface ShowcaseDishCardProps {
  dish: CustomerDish;
}

export function ShowcaseDishCard({ dish }: ShowcaseDishCardProps) {
  const initialImg =
    dish.imageUrl && dish.imageUrl.trim().length > 0
      ? dish.imageUrl
      : FALLBACK_DISH_IMAGE;
  const [imgSrc, setImgSrc] = React.useState<string>(initialImg);
  const [hasFallback, setHasFallback] = React.useState(false);

  React.useEffect(() => {
    setImgSrc(
      dish.imageUrl && dish.imageUrl.trim().length > 0
        ? dish.imageUrl
        : FALLBACK_DISH_IMAGE,
    );
    setHasFallback(false);
  }, [dish.imageUrl]);

  const handleImageError = () => {
    if (!hasFallback) {
      setHasFallback(true);
      setImgSrc(FALLBACK_DISH_IMAGE);
    }
  };

  const trimmedDescription = dish.description?.trim() ?? '';

  return (
    <article className="bg-white border border-[#E9E4DC] rounded-lg overflow-hidden flex flex-col transition-shadow hover:shadow-md">
      {/* Dish Photo */}
      <div className="relative aspect-4/3 w-full bg-[#E9E4DC]/40 overflow-hidden">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img
          src={imgSrc}
          alt={dish.name}
          onError={handleImageError}
          className="w-full h-full object-cover"
          loading="lazy"
        />
        {dish.badge && (
          <span className="absolute top-2.5 left-2.5 px-2.5 py-1 rounded bg-[#8C1D2C] text-white text-xs font-semibold shadow-xs">
            {dish.badge}
          </span>
        )}
      </div>

      {/* Dish Info — no ordering controls, blank description if missing */}
      <div className="p-4 flex-1 flex flex-col justify-between">
        <div>
          <h3 className="text-base font-bold text-[#141210] leading-snug">
            {dish.name}
          </h3>
          {trimmedDescription.length > 0 && (
            <p className="mt-1.5 text-xs text-[#7A6A58] leading-relaxed line-clamp-3">
              {trimmedDescription}
            </p>
          )}
        </div>

        <div className="mt-4 pt-3 border-t border-[#E9E4DC]/60 flex items-center justify-between">
          <span className="text-sm font-bold text-[#8C1D2C] ops-nums">
            {formatVnd(dish.price)}
          </span>
        </div>
      </div>
    </article>
  );
}
