'use client';

import * as React from 'react';
import Image from 'next/image';

interface HomepageSectionBgProps {
  desktopSrc: string;
  desktopAlt: string;
  mobileSharpSrc?: string;
  mobileBlurSrc?: string;
  mobileAlt?: string;
  priority?: boolean;
}

/**
 * 2-layer bokeh + sharp background for guest homepage sections with subtle GPU parallax.
 * Desktop (>=768px) uses horizontal images; mobile (<768px) uses vertical images.
 */
export function HomepageSectionBg({
  desktopSrc,
  desktopAlt,
  mobileSharpSrc,
  mobileBlurSrc,
  mobileAlt,
  priority = false,
}: HomepageSectionBgProps) {
  const containerRef = React.useRef<HTMLDivElement | null>(null);
  const layerRef = React.useRef<HTMLDivElement | null>(null);

  React.useEffect(() => {
    if (
      typeof window === 'undefined' ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ) {
      return;
    }

    let rafId = 0;
    const updateParallax = () => {
      rafId = 0;
      const container = containerRef.current;
      const layer = layerRef.current;
      if (!container || !layer) return;

      const rect = container.getBoundingClientRect();
      const vh = window.innerHeight || 800;

      if (priority) {
        // Hero: scale(1.05 -> 1) and gentle fade as user scrolls down
        const progress = Math.max(0, Math.min(1, -rect.top / Math.max(1, rect.height)));
        const scale = 1.05 - progress * 0.05;
        const opacity = 1 - progress * 0.25;
        layer.style.transform = `scale(${scale.toFixed(4)})`;
        layer.style.opacity = opacity.toFixed(3);
      } else {
        // Section: subtle +-4% vertical parallax
        const centerProgress = (rect.top + rect.height / 2 - vh / 2) / vh;
        const clamped = Math.max(-1, Math.min(1, centerProgress));
        const translatePct = clamped * 4;
        layer.style.transform = `translate3d(0, ${translatePct.toFixed(2)}%, 0) scale(1.08)`;
      }
    };

    const onScroll = () => {
      if (!rafId) {
        rafId = window.requestAnimationFrame(updateParallax);
      }
    };

    updateParallax();
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => {
      window.removeEventListener('scroll', onScroll);
      if (rafId) window.cancelAnimationFrame(rafId);
    };
  }, [priority]);

  const hasMobile = Boolean(mobileSharpSrc || mobileBlurSrc);
  const sharpMobile = mobileSharpSrc || mobileBlurSrc || desktopSrc;
  const blurMobile = mobileBlurSrc || mobileSharpSrc || desktopSrc;

  return (
    <div
      ref={containerRef}
      className="absolute inset-0 overflow-hidden pointer-events-none"
      aria-hidden="true"
    >
      <div
        ref={layerRef}
        className="absolute inset-0 will-change-transform motion-reduce:!transform-none motion-reduce:!opacity-100"
      >
        {/* Desktop (>=768px): 2-layer bokeh + sharp */}
        <div className="hidden md:block absolute inset-0">
          <Image
            src={desktopSrc}
            alt=""
            fill
            sizes="100vw"
            priority={priority}
            loading={priority ? undefined : 'lazy'}
            className="object-cover object-center scale-110 blur-xl"
          />
          <Image
            src={desktopSrc}
            alt={desktopAlt}
            fill
            sizes="100vw"
            priority={priority}
            loading={priority ? undefined : 'lazy'}
            className="object-cover object-center"
          />
        </div>

        {/* Mobile (<768px): vertical images */}
        {hasMobile && (
          <div className="md:hidden absolute inset-0">
            <Image
              src={blurMobile}
              alt=""
              fill
              sizes="100vw"
              priority={priority}
              loading={priority ? undefined : 'lazy'}
              className="object-cover object-center scale-110 blur-xl"
            />
            <Image
              src={sharpMobile}
              alt={mobileAlt || desktopAlt}
              fill
              sizes="100vw"
              priority={priority}
              loading={priority ? undefined : 'lazy'}
              className="object-cover object-center"
            />
          </div>
        )}
      </div>

      {/* Dark gradient overlay for #F5F2EA text contrast */}
      <div
        className="absolute inset-0"
        style={{
          background:
            'linear-gradient(to bottom, rgba(20,18,16,0.55), rgba(20,18,16,0.65))',
        }}
      />
    </div>
  );
}
