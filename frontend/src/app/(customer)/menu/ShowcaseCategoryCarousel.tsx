'use client';

import * as React from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import type { CustomerDish } from '../../../lib/customer-menu-data';
import { ShowcaseDishCard } from './ShowcaseDishCard';

interface ShowcaseCategoryCarouselProps {
  dishes: CustomerDish[];
}

export function ShowcaseCategoryCarousel({
  dishes,
}: ShowcaseCategoryCarouselProps) {
  const trackRef = React.useRef<HTMLDivElement | null>(null);
  const cardRefs = React.useRef<(HTMLDivElement | null)[]>([]);
  const [activeIndex, setActiveIndex] = React.useState(0);
  const [openDishId, setOpenDishId] = React.useState<string | null>(null);
  const dragState = React.useRef({
    isDown: false,
    startX: 0,
    scrollLeft: 0,
    movedPx: 0,
  });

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
      movedPx: 0,
    };
  };

  const handleMouseMove = (e: React.MouseEvent<HTMLDivElement>) => {
    const track = trackRef.current;
    if (!track || !dragState.current.isDown) return;
    e.preventDefault();
    const x = e.pageX - track.offsetLeft;
    dragState.current.movedPx = Math.max(
      dragState.current.movedPx,
      Math.abs(x - dragState.current.startX),
    );
    const walk = (x - dragState.current.startX) * 1.2;
    track.scrollLeft = dragState.current.scrollLeft - walk;
  };

  const stopDragging = () => {
    dragState.current.isDown = false;
  };

  const handleToggleCard = (dishId: string) => {
    // Ignore click if user was swiping/dragging horizontally
    if (dragState.current.movedPx > 8) {
      dragState.current.movedPx = 0;
      return;
    }
    setOpenDishId((prev) => (prev === dishId ? null : dishId));
  };

  const isSingle = dishes.length <= 1;

  return (
    <section aria-label="Danh sách món thực đơn">
      {!isSingle && (
        <div className="flex items-center justify-end gap-2 mb-3">
          <button
            type="button"
            onClick={() => scrollToIndex(activeIndex - 1)}
            disabled={activeIndex === 0}
            aria-label="Lướt sang trái"
            className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-lg border border-[#E9E4DC] bg-white text-[#141210] hover:bg-[#E9E4DC]/60 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
          >
            <ChevronLeft className="w-5 h-5" />
          </button>
          <button
            type="button"
            onClick={() => scrollToIndex(activeIndex + 1)}
            disabled={activeIndex >= dishes.length - 1}
            aria-label="Lướt sang phải"
            className="min-h-[44px] min-w-[44px] inline-flex items-center justify-center rounded-lg border border-[#E9E4DC] bg-white text-[#141210] hover:bg-[#E9E4DC]/60 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
          >
            <ChevronRight className="w-5 h-5" />
          </button>
        </div>
      )}

      <div
        ref={trackRef}
        tabIndex={0}
        role="region"
        aria-label="Hàng lướt thực đơn"
        onScroll={handleScroll}
        onKeyDown={handleKeyDown}
        onMouseDown={handleMouseDown}
        onMouseMove={handleMouseMove}
        onMouseUp={stopDragging}
        onMouseLeave={stopDragging}
        className={`flex gap-5 overflow-x-auto snap-x snap-mandatory scroll-smooth py-6 px-[10vw] sm:px-6 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#8C1D2C] rounded-lg select-none cursor-grab active:cursor-grabbing [scrollbar-width:none] [-ms-overflow-style:none] [&::-webkit-scrollbar]:hidden ${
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
            <ShowcaseDishCard
              dish={dish}
              isCentered={idx === activeIndex}
              isOpen={openDishId === dish.id}
              onToggleOpen={() => handleToggleCard(dish.id)}
            />
          </div>
        ))}
      </div>
    </section>
  );
}
