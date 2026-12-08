'use client';

import * as React from 'react';
import Image from 'next/image';

interface BgLayer {
  id: string;
  desktopSrc: string;
  mobileSrc: string;
  alt: string;
  tint: string;
  priority?: boolean;
}

const BG_LAYERS: BgLayer[] = [
  {
    id: 'top',
    desktopSrc: '/images/homepage/desktop-01-pho-hang-ma.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Phố Hàng Mã Hà Nội',
    tint: 'rgba(180, 75, 25, 0.16)', // warm orange
    priority: true,
  },
  {
    id: 'quick',
    desktopSrc: '/images/homepage/desktop-02-ho-guom-thap-rua.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Hồ Gươm Tháp Rùa Hà Nội',
    tint: 'rgba(140, 29, 44, 0.14)',
  },
  {
    id: 'about',
    desktopSrc: '/images/homepage/desktop-05-noi-that-nha-hang.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Không gian nội thất nhà hàng Phố Cổ',
    tint: 'rgba(120, 60, 30, 0.14)',
  },
  {
    id: 'featured',
    desktopSrc: '/images/homepage/desktop-03-pho-tau-hoa.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Phố tàu hỏa Hà Nội',
    tint: 'rgba(140, 29, 44, 0.22)', // burgundy wine
  },
  {
    id: 'kham-pha',
    desktopSrc: '/images/homepage/desktop-04-ta-hien-dem.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Phố Tạ Hiện về đêm',
    tint: 'rgba(20, 13, 10, 0.08)', // neutral
  },
  {
    id: 'booking',
    desktopSrc: '/images/homepage/desktop-05-noi-that-nha-hang.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Không gian đặt bàn Phố Cổ',
    tint: 'rgba(140, 29, 44, 0.16)',
  },
  {
    id: 'contact',
    desktopSrc: '/images/homepage/desktop-01-pho-hang-ma.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Phố Cổ Hà Nội',
    tint: 'rgba(190, 130, 35, 0.16)', // warm gold
  },
  {
    id: 'footer',
    desktopSrc: '/images/homepage/desktop-04-ta-hien-dem.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Phố Cổ Hà Nội về đêm',
    tint: 'rgba(20, 13, 10, 0.12)',
  },
];

/**
 * Fixed full-viewport background stack with IntersectionObserver crossfade,
 * opening hero zoom (1.2 -> 1), Ken Burns scale, and per-scene color tint.
 */
export function HomepageBgStack() {
  const [activeId, setActiveId] = React.useState<string>('top');
  const [heroLoaded, setHeroLoaded] = React.useState(false);

  React.useEffect(() => {
    const id = window.requestAnimationFrame(() => setHeroLoaded(true));
    const targets = Array.from(
      document.querySelectorAll<HTMLElement>('[data-bg-section]'),
    );
    if (targets.length === 0) return () => window.cancelAnimationFrame(id);

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            const sectionId = entry.target.getAttribute('data-bg-section');
            if (sectionId) setActiveId(sectionId);
          }
        }
      },
      { rootMargin: '-50% 0px -50% 0px' },
    );

    for (const el of targets) observer.observe(el);
    return () => {
      window.cancelAnimationFrame(id);
      observer.disconnect();
    };
  }, []);

  const activeLayer = BG_LAYERS.find((l) => l.id === activeId) ?? BG_LAYERS[0];

  return (
    <div
      className="bg-stack fixed inset-0 z-0 bg-[#140d0a] overflow-hidden pointer-events-none"
      aria-hidden="true"
    >
      {BG_LAYERS.map((layer) => {
        const isActive = layer.id === activeId;
        const scaleClass =
          layer.id === 'top' && !heroLoaded
            ? 'scale-[1.2]'
            : isActive
              ? 'scale-100'
              : 'scale-[1.08]';
        return (
          <div
            key={layer.id}
            className={`bg absolute inset-0 will-change-[opacity,transform] transition-[opacity,transform] duration-[1000ms,1600ms] ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:transition-none motion-reduce:scale-100 ${
              isActive ? 'on opacity-100' : 'opacity-0'
            } ${scaleClass}`}
          >
            {/* Desktop (>=768px) */}
            <div className="hidden md:block absolute inset-0">
              <Image
                src={layer.desktopSrc}
                alt={layer.alt}
                fill
                sizes="100vw"
                priority={Boolean(layer.priority)}
                loading={layer.priority ? undefined : 'lazy'}
                className="object-cover object-center"
              />
            </div>
            {/* Mobile (<768px) */}
            <div className="md:hidden absolute inset-0">
              <Image
                src={layer.mobileSrc}
                alt={layer.alt}
                fill
                sizes="100vw"
                priority={Boolean(layer.priority)}
                loading={layer.priority ? undefined : 'lazy'}
                className="object-cover object-center"
              />
            </div>
          </div>
        );
      })}

      {/* Per-scene color grade tint */}
      <div
        className="absolute inset-0 transition-colors duration-1000 ease-out"
        style={{ backgroundColor: activeLayer.tint }}
      />

      {/* Warm gradient overlay */}
      <div
        className="absolute inset-0"
        style={{
          background:
            'linear-gradient(180deg, rgba(20,13,10,0.35) 0%, rgba(20,13,10,0.55) 50%, rgba(20,13,10,0.75) 100%)',
        }}
      />
    </div>
  );
}
