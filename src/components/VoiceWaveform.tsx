import { useEffect, useState } from 'react';
import { AssistantStatus } from '../domain/models';

interface VoiceWaveformProps {
  status: AssistantStatus;
}

const BAR_COUNT = 24;

export function VoiceWaveform({ status }: VoiceWaveformProps) {
  const [phase, setPhase] = useState(0);

  const isAnimating =
    status.type === 'Listening' ||
    status.type === 'Speaking' ||
    status.type === 'Processing';

  useEffect(() => {
    if (!isAnimating) return;
    let rafId = 0;
    let lastTime = performance.now();

    const step = (now: number) => {
      const dt = (now - lastTime) / 1000;
      lastTime = now;
      setPhase((prev) => (prev + dt * 5.2) % (Math.PI * 2));
      rafId = window.requestAnimationFrame(step);
    };

    rafId = window.requestAnimationFrame(step);
    return () => window.cancelAnimationFrame(rafId);
  }, [isAnimating]);

  let barColor = 'color-mix(in srgb, var(--md-primary) 35%, transparent)';
  if (status.type === 'Listening') barColor = 'var(--md-secondary)';
  else if (status.type === 'Speaking') barColor = 'var(--md-tertiary)';
  else if (status.type === 'Processing') barColor = 'var(--md-primary)';
  else if (status.type === 'Error') barColor = 'var(--status-error)';

  let activityLevel = 0.14;
  if (status.type === 'Listening') {
    activityLevel = Math.min(1, Math.max(0.35, 0.35 + (status.rmsDb / 12) * 0.65));
  } else if (status.type === 'Speaking') {
    activityLevel = 0.72;
  } else if (status.type === 'Processing') {
    activityLevel = 0.45;
  }

  return (
    <div
      className="flex h-[52px] w-full items-center justify-between gap-1 px-1"
      aria-hidden="true"
    >
      {Array.from({ length: BAR_COUNT }).map((_, i) => {
        const normalizedPos = i / (BAR_COUNT - 1);
        const envelope = Math.max(0.2, Math.sin(normalizedPos * Math.PI));
        const wave =
          status.type === 'Idle' || status.type === 'Error'
            ? 0.25
            : Math.max(0.18, Math.abs(Math.sin(phase + i * 0.55)));
        const heightPct = Math.max(12, Math.round(86 * envelope * wave * activityLevel));

        return (
          <div
            key={i}
            className="flex-1 rounded-full transition-[background-color] duration-200"
            style={{
              height: `${heightPct}%`,
              backgroundColor: barColor,
            }}
          />
        );
      })}
    </div>
  );
}
