'use client';

import * as React from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import type { CustomerDish } from '../../../lib/customer-menu-data';

interface ShowcaseStageProps {
  dishes: CustomerDish[];
}

const CATEGORY_TAG: Record<string, string> = {
  APPETIZER: 'Khai vị đặc trưng',
  MAIN: 'Món chính tinh hoa',
  SOUP: 'Món nước & Lẩu',
  DESSERT: 'Tráng miệng thanh vị',
  DRINK: 'Thức uống pha chế',
};

export function ShowcaseStage({ dishes }: ShowcaseStageProps) {
  const stageRef = React.useRef<HTMLElement | null>(null);
  const trackRef = React.useRef<HTMLDivElement | null>(null);
  const cardRefs = React.useRef<(HTMLButtonElement | null)[]>([]);
  const [activeIndex, setActiveIndex] = React.useState(0);
  const [isDragging, setIsDragging] = React.useState(false);
  const [isInView, setIsInView] = React.useState(true);
  const [isPaused, setIsPaused] = React.useState(false);

  const dragRef = React.useRef({
    down: false,
    startX: 0,
    scrollLeft: 0,
    moved: 0,
  });
  const resumeTimerRef = React.useRef<ReturnType<typeof setTimeout> | null>(null);
  const rafRef = React.useRef<number | null>(null);

  const pauseAndScheduleResume = React.useCallback(() => {
    setIsPaused(true);
    if (resumeTimerRef.current) clearTimeout(resumeTimerRef.current);
    resumeTimerRef.current = setTimeout(() => {
      setIsPaused(false);
    }, 6000);
  }, []);

  React.useEffect(() => {
    return () => {
      if (resumeTimerRef.current) clearTimeout(resumeTimerRef.current);
    };
  }, []);

  // Observe whether stage is in viewport (threshold 0.5)
  React.useEffect(() => {
    const el = stageRef.current;
    if (!el || typeof IntersectionObserver === 'undefined') return;
    const obs = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          setIsInView(entry.isIntersecting);
        }
      },
      { threshold: 0.5 },
    );
    obs.observe(el);
    return () => obs.disconnect();
  }, []);

  // Continuous pixel-by-pixel rAF transform & opacity via CSS vars --d and --s
  const updateCardMetrics = React.useCallback(() => {
    const track = trackRef.current;
    if (!track || dishes.length === 0) return;

    const trackRect = track.getBoundingClientRect();
    const viewportCenter = trackRect.left + trackRect.width / 2;

    let closestIdx = 0;
    let minDist = Infinity;

    for (let i = 0; i < dishes.length; i++) {
      const card = cardRefs.current[i];
      if (!card) continue;
      const r = card.getBoundingClientRect();
      const cardCenter = r.left + r.width / 2;
      const delta = cardCenter - viewportCenter;
      const absDelta = Math.abs(delta);
      const stride = Math.max(1, r.width + 24);
      const d = Math.min(1.5, absDelta / stride);
      const s = Math.max(-1, Math.min(1, delta / stride));

      card.style.setProperty('--d', d.toFixed(4));
      card.style.setProperty('--s', s.toFixed(4));

      if (absDelta < minDist) {
        minDist = absDelta;
        closestIdx = i;
      }
    }

    setActiveIndex(closestIdx);
  }, [dishes.length]);

  React.useEffect(() => {
    updateCardMetrics();
    const onResize = () => updateCardMetrics();
    window.addEventListener('resize', onResize);
    return () => {
      window.removeEventListener('resize', onResize);
      if (rafRef.current != null) {
        window.cancelAnimationFrame(rafRef.current);
        rafRef.current = null;
      }
    };
  }, [updateCardMetrics]);

  const handleScroll = React.useCallback(() => {
    if (rafRef.current != null) return;
    rafRef.current = window.requestAnimationFrame(() => {
      updateCardMetrics();
      rafRef.current = null;
    });
  }, [updateCardMetrics]);

  const scrollToIndex = React.useCallback(
    (idx: number, userTriggered = false) => {
      if (dishes.length === 0) return;
      if (userTriggered) pauseAndScheduleResume();
      const targetIdx = ((idx % dishes.length) + dishes.length) % dishes.length;
      const track = trackRef.current;
      const card = cardRefs.current[targetIdx];
      if (!track || !card) return;

      const targetLeft =
        card.offsetLeft - (track.clientWidth - card.offsetWidth) / 2;
      track.scrollTo({ left: targetLeft, behavior: 'smooth' });
    },
    [dishes.length, pauseAndScheduleResume],
  );

  // Auto-advance every 4.5s when idle & in view (respects prefers-reduced-motion)
  React.useEffect(() => {
    if (dishes.length <= 1 || !isInView || isPaused) return;
    if (
      typeof window !== 'undefined' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ) {
      return;
    }
    const timer = setInterval(() => {
      scrollToIndex(activeIndex + 1, false);
    }, 4500);
    return () => clearInterval(timer);
  }, [dishes.length, isInView, isPaused, activeIndex, scrollToIndex]);

  const handleKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    if (e.key === 'ArrowRight') {
      e.preventDefault();
      scrollToIndex(activeIndex + 1, true);
    } else if (e.key === 'ArrowLeft') {
      e.preventDefault();
      scrollToIndex(activeIndex - 1, true);
    }
  };

  const handleMouseDown = (e: React.MouseEvent<HTMLDivElement>) => {
    const track = trackRef.current;
    if (!track) return;
    pauseAndScheduleResume();
    setIsDragging(true);
    dragRef.current = {
      down: true,
      startX: e.pageX - track.offsetLeft,
      scrollLeft: track.scrollLeft,
      moved: 0,
    };
  };

  const handleMouseMove = (e: React.MouseEvent<HTMLDivElement>) => {
    const track = trackRef.current;
    if (!track || !dragRef.current.down) return;
    e.preventDefault();
    const x = e.pageX - track.offsetLeft;
    dragRef.current.moved = Math.max(
      dragRef.current.moved,
      Math.abs(x - dragRef.current.startX),
    );
    track.scrollLeft = dragRef.current.scrollLeft - (x - dragRef.current.startX) * 1.15;
  };

  const stopDragging = () => {
    dragRef.current.down = false;
    setIsDragging(false);
  };

  const progressPct =
    dishes.length > 0 ? ((activeIndex + 1) / dishes.length) * 100 : 0;

  return (
    <section
      ref={stageRef}
      aria-label="Sân khấu trình chiếu thực đơn"
      className="relative w-full min-h-[calc(100svh-4rem)] flex flex-col justify-center overflow-hidden bg-[#120b08] py-12"
      style={{ '--card-w': 'clamp(230px, 26vw, 360px)' } as React.CSSProperties}
    >
      {/* Blurred Dish Background Stack (crossfade 1.2s + Ken Burns 10s) */}
      <div className="absolute inset-0 overflow-hidden pointer-events-none" aria-hidden="true">
        {dishes.map((dish, idx) => {
          const isCurrent = idx === activeIndex;
          return (
            <div
              key={dish.id}
              className={`absolute inset-0 transition-opacity duration-[1200ms] ease-out motion-reduce:transition-none ${
                isCurrent ? 'opacity-100' : 'opacity-0'
              }`}
            >
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={dish.imageUrl}
                alt=""
                className={`w-full h-full object-cover blur-[18px] brightness-[0.5] saturate-[1.2] transition-transform duration-[10000ms] ease-linear motion-reduce:transition-none motion-reduce:scale-100 ${
                  isCurrent ? 'scale-100' : 'scale-[1.15]'
                }`}
              />
            </div>
          );
        })}

        {/* Vignette + seamless top/bottom fade into #120b08 */}
        <div
          className="absolute inset-0"
          style={{
            background:
              'radial-gradient(circle at center, transparent 25%, rgba(18,11,8,0.65) 100%), linear-gradient(to bottom, #120b08 0%, transparent 16%, transparent 84%, #120b08 100%)',
          }}
        />
      </div>

      {/* Full-width Horizontal Card Track */}
      <div
        ref={trackRef}
        tabIndex={0}
        role="region"
        aria-label="Danh sách món ăn trình chiếu"
        onScroll={handleScroll}
        onKeyDown={handleKeyDown}
        onMouseDown={handleMouseDown}
        onMouseMove={handleMouseMove}
        onMouseUp={stopDragging}
        onMouseLeave={stopDragging}
        onTouchStart={pauseAndScheduleResume}
        style={{ paddingInline: 'calc(50% - var(--card-w) / 2)' }}
        className={`relative z-10 flex items-center gap-6 overflow-x-auto py-8 focus:outline-none select-none cursor-grab active:cursor-grabbing [scrollbar-width:none] [-ms-overflow-style:none] [&::-webkit-scrollbar]:hidden ${
          isDragging ? 'snap-none' : 'snap-x snap-mandatory scroll-smooth'
        }`}
      >
        {dishes.map((dish, idx) => {
          const isCentered = idx === activeIndex;
          return (
            <button
              key={dish.id}
              type="button"
              ref={(el) => {
                cardRefs.current[idx] = el;
              }}
              data-centered={isCentered ? 'true' : 'false'}
              aria-label={dish.name}
              onClick={() => {
                if (dragRef.current.moved > 8) {
                  dragRef.current.moved = 0;
                  return;
                }
                scrollToIndex(idx, true);
              }}
              style={
                {
                  '--d': isCentered ? 0 : 1,
                  '--s': 0,
                  width: 'var(--card-w)',
                  transform: 'scale(calc(1 - var(--d) * 0.2))',
                  opacity: 'calc(1 - var(--d) * 0.5)',
                } as React.CSSProperties
              }
              className={`group relative flex-none aspect-[3/4] rounded-[22px] overflow-hidden snap-center bg-[#1c120e] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#F5F2EA] will-change-[transform,opacity] ${
                isCentered
                  ? 'z-10 shadow-[0_24px_60px_rgba(190,40,55,0.6)] animate-[stageFloat_7s_ease-in-out_infinite] motion-reduce:animate-none'
                  : 'z-0 shadow-lg'
              }`}
            >
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={dish.imageUrl}
                alt={dish.name}
                draggable={false}
                style={{
                  transform:
                    'translateX(calc(var(--s) * -7%)) scale(1.16)',
                }}
                className="w-full h-full object-cover saturate-[1.2] will-change-transform motion-reduce:!transform-none"
              />
              <div
                className="absolute inset-0 pointer-events-none"
                style={{
                  background:
                    'radial-gradient(circle at center, transparent 55%, rgba(18,11,8,0.45) 100%)',
                }}
              />
            </button>
          );
        })}
      </div>

      {/* Always-visible Stacked Caption (crossfade + slide up, no price) */}
      <div
        aria-live="polite"
        className="relative z-10 max-w-xl mx-auto px-4 mt-2 min-h-[120px] grid place-items-center text-center"
      >
        {dishes.map((dish, idx) => {
          const isCurrent = idx === activeIndex;
          const tag = CATEGORY_TAG[dish.subCategory || 'MAIN'] || 'Món đặc trưng';
          const trimmedDesc = dish.description?.trim() ?? '';
          return (
            <div
              key={dish.id}
              aria-hidden={!isCurrent}
              className={`col-start-1 row-start-1 flex flex-col items-center transition-[opacity,transform] duration-700 ease-[cubic-bezier(0.22,1,0.36,1)] motion-reduce:transition-opacity motion-reduce:duration-200 motion-reduce:!transform-none ${
                isCurrent
                  ? 'opacity-100 translate-y-0 pointer-events-auto'
                  : 'opacity-0 translate-y-[18px] pointer-events-none'
              }`}
            >
              <span className="text-[11px] font-semibold uppercase tracking-[0.22em] text-[#F5F2EA]/70">
                {tag}
              </span>
              <h3 className="mt-1.5 text-2xl sm:text-3xl font-bold text-[#F5F2EA] tracking-tight">
                {dish.name}
              </h3>
              {trimmedDesc.length > 0 && (
                <p className="mt-2 text-sm text-[#F5F2EA]/80 leading-relaxed [text-wrap:balance] max-w-md">
                  {trimmedDesc}
                </p>
              )}
            </div>
          );
        })}
      </div>

      {/* Thumb-reachable Prev/Next Controls + Progress Bar */}
      {dishes.length > 1 && (
        <div className="relative z-10 mt-6 flex items-center justify-center gap-4 px-4">
          <button
            type="button"
            onClick={() => scrollToIndex(activeIndex - 1, true)}
            aria-label="Món trước"
            className="w-11 h-11 rounded-full border border-[#F5F2EA]/25 bg-[#120b08]/70 hover:bg-[#8C1D2C] hover:border-[#8C1D2C] text-[#F5F2EA] inline-flex items-center justify-center transition-colors"
          >
            <ChevronLeft className="w-5 h-5" />
          </button>

          <div
            className="w-32 sm:w-44 h-1 rounded-full bg-[#F5F2EA]/20 overflow-hidden"
            role="progressbar"
            aria-valuemin={1}
            aria-valuemax={dishes.length}
            aria-valuenow={activeIndex + 1}
          >
            <div
              className="h-full bg-[#8C1D2C] transition-[width] duration-500 ease-out"
              style={{ width: `${progressPct}%` }}
            />
          </div>

          <button
            type="button"
            onClick={() => scrollToIndex(activeIndex + 1, true)}
            aria-label="Món tiếp theo"
            className="w-11 h-11 rounded-full border border-[#F5F2EA]/25 bg-[#120b08]/70 hover:bg-[#8C1D2C] hover:border-[#8C1D2C] text-[#F5F2EA] inline-flex items-center justify-center transition-colors"
          >
            <ChevronRight className="w-5 h-5" />
          </button>
        </div>
      )}

      <style jsx>{`
        @keyframes stageFloat {
          0%,
          100% {
            transform: scale(calc(1 - var(--d) * 0.2)) translateY(0px);
          }
          50% {
            transform: scale(calc(1 - var(--d) * 0.2)) translateY(-8px);
          }
        }
      `}</style>
    </section>
  );
}
