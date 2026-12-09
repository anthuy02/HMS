import type { CSSProperties } from 'react';
import './SegmentedControl.css';

interface SegmentedControlProps<T extends string> {
  label: string;
  options: readonly { value: T; label: string }[];
  value: T | null;
  onChange: (value: T) => void;
}

export function SegmentedControl<T extends string>({ label, options, value, onChange }: SegmentedControlProps<T>) {
  const index = options.findIndex((option) => option.value === value);
  const trackStyle = {
    '--segment-count': options.length,
    '--segment-offset': `${Math.max(index, 0) * 100}%`,
  } as CSSProperties;

  return (
    <div className="hms-segmented-control" role="group" aria-label={label}>
      <div className="hms-segmented-track" style={trackStyle}>
        <span className="hms-segmented-indicator" aria-hidden="true" data-visible={index >= 0} />
        {options.map((option) => (
          <button
            key={option.value}
            type="button"
            className="hms-segmented-option"
            aria-pressed={option.value === value}
            onClick={() => onChange(option.value)}
          >
            {option.label}
          </button>
        ))}
      </div>
    </div>
  );
}
