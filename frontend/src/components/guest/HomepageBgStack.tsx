'use client';

import * as React from 'react';
import Image from 'next/image';

interface BgLayer {
  id: string;
  desktopSrc: string;
  mobileSrc: string;
  alt: string;
  priority?: boolean;
}

const BG_LAYERS: BgLayer[] = [
  {
    id: 'top',
    desktopSrc: '/images/homepage/desktop-01-pho-hang-ma.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Phố Hàng Mã Hà Nội',
    priority: true,
  },
  {
    id: 'quick',
    desktopSrc: '/images/homepage/desktop-02-ho-guom-thap-rua.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Hồ Gươm Tháp Rùa Hà Nội',
  },
  {
    id: 'about',
    desktopSrc: '/images/homepage/desktop-05-noi-that-nha-hang.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Không gian nội thất nhà hàng Phố Cổ',
  },
  {
    id: 'featured',
    desktopSrc: '/images/homepage/desktop-03-pho-tau-hoa.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Phố tàu hỏa Hà Nội',
  },
  {
    id: 'kham-pha',
    desktopSrc: '/images/homepage/desktop-04-ta-hien-dem.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Phố Tạ Hiện về đêm',
  },
  {
    id: 'danh-gia',
    desktopSrc: '/images/homepage/desktop-02-ho-guom-thap-rua.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Hồ Gươm Hà Nội',
  },
  {
    id: 'booking',
    desktopSrc: '/images/homepage/desktop-05-noi-that-nha-hang.webp',
    mobileSrc: '/images/homepage/mobile-01-hem-tau-hoa-den-long.webp',
    alt: 'Không gian đặt bàn Phố Cổ',
  },
  {
    id: 'contact',
    desktopSrc: '/images/homepage/desktop-01-pho-hang-ma.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Phố Cổ Hà Nội',
  },
  {
    id: 'footer',
    desktopSrc: '/images/homepage/desktop-04-ta-hien-dem.webp',
    mobileSrc: '/images/homepage/mobile-02-hem-den-long-dem.webp',
    alt: 'Phố Cổ Hà Nội về đêm',
  },
];

/**
 * Fixed full-viewport background stack with IntersectionObserver crossfade
 * and subtle Ken Burns scale. Respects prefers-reduced-motion.
 */
export function HomepageBgStack() {
  const [activeId, setActiveId] = React.useState<string>('top');

  React.useEffect(() => {
    const targets = Array.from(
      document.querySelectorAll<HTMLElement>('[data-bg-section]'),
    );
    if (targets.length === 0) return;

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            const id = entry.target.getAttribute('data-bg-section');
            if (id) setActiveId(id);
          }
        }
      },
      { rootMargin: '-50% 0px -50% 0px' },
    );

    for (const el of targets) observer.observe(el);
    return () => observer.disconnect();
  }, []);

  return (
    <div
      className="bg-stack fixed inset-0 -z-10 bg-[#140d0a] overflow-hidden pointer-events-none"
      aria-hidden="true"
    >
      {BG_LAYERS.map((layer) => {
        const isActive = layer.id === activeId;
        return (
          <div
            key={layer.id}
            className={`bg absolute inset-0 will-change-[opacity,transform] transition-[opacity,transform] duration-[1000ms,7000ms] ease-out motion-reduce:transition-none motion-reduce:scale-100 ${
              isActive ? 'on opacity-100 scale-100' : 'opacity-0 scale-[1.08]'
            }`}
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
