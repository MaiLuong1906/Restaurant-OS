'use client';

import * as React from 'react';

interface RevealSectionProps {
  children: React.ReactNode;
  delayMs?: number;
  className?: string;
}

/**
 * Scroll reveal using [data-r] + .in class.
 * Adds `js` class to <html> on mount so content is visible by default without JS.
 */
export function RevealSection({
  children,
  delayMs = 0,
  className = '',
}: RevealSectionProps) {
  const ref = React.useRef<HTMLDivElement | null>(null);
  const [visible, setVisible] = React.useState(false);

  React.useEffect(() => {
    document.documentElement.classList.add('js');
    const el = ref.current;
    if (!el) return;

    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      setVisible(true);
      return;
    }

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            setVisible(true);
            observer.disconnect();
            break;
          }
        }
      },
      { threshold: 0.12 },
    );

    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  return (
    <div
      ref={ref}
      data-r=""
      style={{ transitionDelay: visible && delayMs > 0 ? `${delayMs}ms` : '0ms' }}
      className={`${visible ? 'in' : ''} ${className}`}
    >
      {children}
    </div>
  );
}
