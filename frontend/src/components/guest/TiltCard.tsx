'use client';

import * as React from 'react';

interface TiltCardProps {
  children: React.ReactNode;
  className?: string;
}

/**
 * GPU 3D tilt (max +-8 deg) + radial cursor border glow.
 * Placed INSIDE reveal wrappers so transforms never conflict.
 */
export function TiltCard({ children, className = '' }: TiltCardProps) {
  const cardRef = React.useRef<HTMLDivElement | null>(null);
  const [style, setStyle] = React.useState<React.CSSProperties>({});

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.pointerType !== 'mouse') return;
    if (
      typeof window !== 'undefined' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ) {
      return;
    }
    const el = cardRef.current;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    const px = (e.clientX - rect.left) / Math.max(1, rect.width);
    const py = (e.clientY - rect.top) / Math.max(1, rect.height);
    // Max +-8 deg
    const rotY = (px - 0.5) * 16;
    const rotX = (0.5 - py) * 16;

    setStyle({
      transform: `perspective(900px) rotateX(${rotX.toFixed(2)}deg) rotateY(${rotY.toFixed(2)}deg)`,
      backgroundImage: `radial-gradient(240px circle at ${(px * 100).toFixed(1)}% ${(py * 100).toFixed(1)}%, rgba(255, 225, 195, 0.14), transparent 70%)`,
    });
  };

  const handlePointerLeave = () => {
    setStyle({
      transform: 'perspective(900px) rotateX(0deg) rotateY(0deg)',
    });
  };

  return (
    <div
      ref={cardRef}
      onPointerMove={handlePointerMove}
      onPointerLeave={handlePointerLeave}
      style={style}
      className={`transition-transform duration-500 ease-out motion-reduce:!transform-none ${className}`}
    >
      {children}
    </div>
  );
}
