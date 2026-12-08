'use client';

import * as React from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import type { CustomerDish } from '../../../lib/customer-menu-data';
import { ShowcaseDishCard } from './ShowcaseDishCard';

interface ShowcaseCategoryCarouselProps {
  categoryKey: string;
  label: string;
  dishes: CustomerDish[];
}

export function ShowcaseCategoryCarousel({
  categoryKey,
  label,
  dishes,
}: ShowcaseCategoryCarouselProps) {
  const trackRef = React.useRef<HTMLDivElement | null>(null);
  const cardRefs = React.useRef<(HTMLDivElement | null)[]>([]);
  const [activeIndex, setActiveIndex] = React.useState(0);
  const dragState = React.useRef({ isDown: false, startX: 0, scrollLeft: 0 });

  const updateCenterCard = React.useCallback(() => {
    const track = trackRef.current;
    if (!track || dishes.length <= 1) {
      setActiveIndex(0);
      return;
    }

    const trackCenter = track.scrollLeft + track.clientWidth / 2;
    let closestIdx = 0;
    let minDistance = Infinity;

    for (let i = 0; i < dishes.length; i++) {
      const card = cardRefs.current[i];
      if (!card) continue;
      const cardCenter = card.offsetLeft + card.offsetWidth / 2;
      const dist = Math.abs(cardCenter - trackCenter);
      if (dist < minDistance) {
        minDistance = dist;
        closestIdx = i;
      }
    }

    setActiveIndex(closestIdx);
  }, [dishes.length]);

  React.useEffect(() => {
    updateCenterCard();
    const handleResize = () => updateCenterCard();
    window.addEventListener('resize', handleResize);
    return () => window.removeEventListener('resize', handleResize);
  }, [updateCenterCard]);

  const handleScroll = React.useCallback(() => {
    window.requestAnimationFrame(updateCenterCard);
  }, [updateCenterCard]);

  const scrollToIndex = React.useCallback(
    (targetIdx: number) => {
      const clamped = Math.max(0, Math.min(dishes.length - 1, targetIdx));
      const track = trackRef.current;
      const card = cardRefs.current[clamped];
      if (!track || !card) return;

      const targetLeft =
        card.offsetLeft - (track.clientWidth - card.offsetWidth) / 2;
      track.scrollTo({ left: targetLeft, behavior: 'smooth' });
      setActiveIndex(clamped);
    },
    [dishes.length],
  );

  const handleKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    if (e.key === 'ArrowRight') {
      e.preventDefault();
      scrollToIndex(activeIndex + 1);
    } else if (e.key === 'ArrowLeft') {
      e.preventDefault();
      scrollToIndex(activeIndex - 1);
    }
  };

  const handleMouseDown = (e: React.MouseEvent<HTMLDivElement>) => {
    const track = trackRef.current;
    if (!track) return;
    dragState.current = {
      isDown: true,
      startX: e.pageX - track.offsetLeft,
      scrollLeft: track.scrollLeft,
    };
  };

  const handleMouseMove = (e: React.MouseEvent<HTMLDivElement>) => {
    const track = trackRef.current;
    if (!track || !dragState.current.isDown) return;
    e.preventDefault();
    const x = e.pageX - track.offsetLeft;
    const walk = (x - dragState.current.startX) * 1.2;
    track.scrollLeft = dragState.current.scrollLeft - walk;
  };

  const stopDragging = () => {
    dragState.current.isDown = false;
  };

  const isSingle = dishes.length <= 1;

  return (
    <section aria-labelledby={`cat-${categoryKey}`}>
      <div className="flex items-center justify-between border-b border-[#E9E4DC] pb-3 mb-4 gap-3">
        <div className="flex items-baseline gap-3">
          <h2
            id={`cat-${categoryKey}`}
            className="text-xl sm:text-2xl font-bold text-[#141210] tracking-tight"
          >
            {label}
          </h2>
          <span className="text-xs font-semibold text-[#7A6A58]">
            {dishes.length} món
          </span>
        </div>

        {!isSingle && (
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => scrollToIndex(activeIndex - 1)}
              disabled={activeIndex === 0}
              aria-label={`Lướt sang trái trong ${label}`}
              className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-lg border border-[#E9E4DC] bg-white text-[#141210] hover:bg-[#E9E4DC]/60 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
            >
              <ChevronLeft className="w-5 h-5" />
            </button>
            <button
              type="button"
              onClick={() => scrollToIndex(activeIndex + 1)}
              disabled={activeIndex >= dishes.length - 1}
              aria-label={`Lướt sang phải trong ${label}`}
              className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-lg border border-[#E9E4DC] bg-white text-[#141210] hover:bg-[#E9E4DC]/60 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
            >
              <ChevronRight className="w-5 h-5" />
            </button>
          </div>
        )}
      </div>

      <div
        ref={trackRef}
        tabIndex={0}
        role="region"
        aria-label={`Danh sách món ${label}`}
        onScroll={handleScroll}
        onKeyDown={handleKeyDown}
        onMouseDown={handleMouseDown}
        onMouseMove={handleMouseMove}
        onMouseUp={stopDragging}
        onMouseLeave={stopDragging}
        className={`flex gap-5 overflow-x-auto snap-x snap-mandatory scroll-smooth py-5 px-[10vw] sm:px-6 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#8C1D2C] rounded-lg select-none cursor-grab active:cursor-grabbing [scrollbar-width:none] [-ms-overflow-style:none] [&::-webkit-scrollbar]:hidden ${
          isSingle ? 'justify-center' : ''
        }`}
      >
        {dishes.map((dish, idx) => (
          <div
            key={dish.id}
            ref={(el) => {
              cardRefs.current[idx] = el;
            }}
            className="flex-none w-[80vw] sm:w-[300px] snap-center"
          >
            <ShowcaseDishCard dish={dish} isCentered={idx === activeIndex} />
          </div>
        ))}
      </div>
    </section>
  );
}
