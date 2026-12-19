'use client';

import * as React from 'react';

/**
 * Fixed atmospheric layer: subtle vignette + film grain + warm cursor glow
 * (fine pointer only, disabled on touch & prefers-reduced-motion).
 */
export function HomepageAtmosphere() {
  const glowRef = React.useRef<HTMLDivElement | null>(null);

  React.useEffect(() => {
    if (
      typeof window === 'undefined' ||
      window.matchMedia('(pointer: coarse)').matches ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ) {
      return;
    }

    let targetX = window.innerWidth / 2;
    let targetY = window.innerHeight / 2;
    let curX = targetX;
    let curY = targetY;
    let rafId = 0;

    const onMove = (e: MouseEvent) => {
      targetX = e.clientX;
      targetY = e.clientY;
    };

    const tick = () => {
      curX += (targetX - curX) * 0.08;
      curY += (targetY - curY) * 0.08;
      if (glowRef.current) {
        glowRef.current.style.transform = `translate3d(${(curX - 240).toFixed(1)}px, ${(curY - 240).toFixed(1)}px, 0)`;
      }
      rafId = window.requestAnimationFrame(tick);
    };

    window.addEventListener('mousemove', onMove, { passive: true });
    rafId = window.requestAnimationFrame(tick);
    return () => {
      window.removeEventListener('mousemove', onMove);
      if (rafId) window.cancelAnimationFrame(rafId);
    };
  }, []);

  return (
    <div
      className="fixed inset-0 z-[5] pointer-events-none overflow-hidden motion-reduce:hidden"
      aria-hidden="true"
    >
      {/* Vignette */}
      <div
        className="absolute inset-0"
        style={{
          background:
            'radial-gradient(circle at center, transparent 48%, rgba(14, 8, 6, 0.55) 100%)',
        }}
      />

      {/* Film grain (desktop fine pointer only via media query) */}
      <div className="hidden md:block absolute inset-0 opacity-[0.07] mix-blend-overlay homepage-grain" />

      {/* Warm cursor glow (desktop fine pointer only) */}
      <div
        ref={glowRef}
        className="hidden md:block absolute top-0 left-0 w-[480px] h-[480px] rounded-full will-change-transform"
        style={{
          background:
            'radial-gradient(circle, rgba(255, 195, 130, 0.14) 0%, transparent 65%)',
        }}
      />
    </div>
  );
}
