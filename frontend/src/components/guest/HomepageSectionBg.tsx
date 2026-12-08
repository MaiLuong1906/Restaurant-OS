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
 * 2-layer bokeh + sharp background for guest homepage sections.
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
  const hasMobile = Boolean(mobileSharpSrc || mobileBlurSrc);
  const sharpMobile = mobileSharpSrc || mobileBlurSrc || desktopSrc;
  const blurMobile = mobileBlurSrc || mobileSharpSrc || desktopSrc;

  return (
    <div className="absolute inset-0 overflow-hidden pointer-events-none" aria-hidden="true">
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
