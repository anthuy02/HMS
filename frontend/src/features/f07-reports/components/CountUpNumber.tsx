import { useEffect, useState } from 'react';

interface CountUpNumberProps {
  target: number;
  delay: number;
  format?: (value: number) => string;
}

const formatNumber = (value: number) => value.toLocaleString('vi-VN');

export function CountUpNumber({ target, delay, format = formatNumber }: CountUpNumberProps) {
  const [value, setValue] = useState(0);

  useEffect(() => {
    if (target === 0 || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      setValue(target);
      return;
    }

    let frame = 0;
    const start = performance.now() + delay;
    const step = (now: number) => {
      const progress = Math.min(1, Math.max(0, (now - start) / 520));
      setValue(Math.round(target * (1 - (1 - progress) ** 3)));
      if (progress < 1) frame = window.requestAnimationFrame(step);
    };
    frame = window.requestAnimationFrame(step);
    return () => window.cancelAnimationFrame(frame);
  }, [target, delay]);

  return <span aria-label={format(target)}><span aria-hidden="true">{format(value)}</span></span>;
}
