'use client';

import * as React from 'react';

interface MaskRevealTextProps {
  text: string;
  as?: 'h1' | 'h2';
  className?: string;
}

/**
 * Word-by-word mask reveal with 70ms stagger and 0.2em vertical padding
 * so Vietnamese diacritics (ế, ổ, ữ...) are never clipped.
 */
export function MaskRevealText({
  text,
  as: Tag = 'h1',
  className = '',
}: MaskRevealTextProps) {
  const [revealed, setRevealed] = React.useState(false);

  React.useEffect(() => {
    const id = window.requestAnimationFrame(() => setRevealed(true));
    return () => window.cancelAnimationFrame(id);
  }, []);

  const words = text.split(/\s+/).filter(Boolean);

  return (
    <Tag className={className} aria-label={text}>
      {words.map((word, idx) => (
        <span
          key={`${word}-${idx}`}
          className="inline-block overflow-hidden py-[0.2em] -my-[0.2em] mr-[0.28em] last:mr-0 align-bottom"
        >
          <span
            style={{ transitionDelay: `${100 + idx * 70}ms` }}
            className={`inline-block transition-[transform,opacity] duration-700 ease-[cubic-bezier(0.22,0.8,0.2,1)] motion-reduce:transition-none motion-reduce:translate-y-0 motion-reduce:opacity-100 ${
              revealed ? 'translate-y-0 opacity-100' : 'translate-y-[105%] opacity-0'
            }`}
          >
            {word}
          </span>
        </span>
      ))}
    </Tag>
  );
}
