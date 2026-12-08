'use client';

import * as React from 'react';
import { FALLBACK_DISH_IMAGE, type CustomerDish } from '../../../lib/customer-menu-data';
import { formatVnd } from '../../../lib/formatMoney';

interface ShowcaseDishCardProps {
  dish: CustomerDish;
  isCentered?: boolean;
  isOpen?: boolean;
  onToggleOpen?: () => void;
}

export function ShowcaseDishCard({
  dish,
  isCentered = true,
  isOpen = false,
  onToggleOpen,
}: ShowcaseDishCardProps) {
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
    <article
      tabIndex={0}
      data-centered={isCentered ? 'true' : 'false'}
      data-overlay-open={isOpen ? 'true' : 'false'}
      onClick={onToggleOpen}
      aria-label={dish.name}
      className={`group relative bg-white border border-[#E9E4DC] rounded-xl overflow-hidden aspect-[4/3] cursor-pointer focus:outline-none focus-visible:ring-2 focus-visible:ring-[#8C1D2C] transition-[transform,opacity] duration-300 ease-out motion-reduce:transition-none ${
        isCentered
          ? 'scale-[1.06] -translate-y-2 opacity-100 z-10 shadow-xl motion-reduce:scale-100 motion-reduce:translate-y-0'
          : 'scale-[0.96] opacity-90 z-0 shadow-xs motion-reduce:scale-100'
      }`}
    >
      {/* Dish Photo */}
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img
        src={imgSrc}
        alt={dish.name}
        onError={handleImageError}
        className="w-full h-full object-cover"
        loading="lazy"
        draggable={false}
      />

      {dish.badge && (
        <span className="absolute top-2.5 left-2.5 px-2.5 py-1 rounded bg-[#8C1D2C] text-white text-xs font-semibold shadow-xs z-10">
          {dish.badge}
        </span>
      )}

      {/* Hover / Tap / Focus Overlay — hidden by default */}
      <div
        className={`absolute inset-x-0 bottom-0 p-4 pt-12 bg-gradient-to-t from-[#141210]/95 via-[#141210]/80 to-transparent text-[#F5F2EA] flex flex-col justify-end pointer-events-none transition-[transform,opacity] duration-250 ease-out motion-reduce:transition-none ${
          isOpen
            ? 'opacity-100 translate-y-0'
            : 'opacity-0 translate-y-3 group-hover:opacity-100 group-hover:translate-y-0 group-focus-within:opacity-100 group-focus-within:translate-y-0 motion-reduce:translate-y-0'
        }`}
      >
        <h3 className="text-base font-bold text-[#F5F2EA] leading-snug">
          {dish.name}
        </h3>
        {trimmedDescription.length > 0 && (
          <p className="mt-1 text-xs text-[#F5F2EA]/85 leading-relaxed line-clamp-2">
            {trimmedDescription}
          </p>
        )}
        <div className="mt-2.5 flex items-center">
          <span className="inline-block px-2.5 py-0.5 rounded bg-[#F5F2EA] text-[#8C1D2C] text-sm font-bold ops-nums">
            {formatVnd(dish.price)}
          </span>
        </div>
      </div>
    </article>
  );
}
