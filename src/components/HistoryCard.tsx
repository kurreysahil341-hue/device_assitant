import { ExternalLink } from 'lucide-react';
import { AssistantLanguage, VoiceHistoryItem } from '../domain/models';
import { pick } from '../utils/bilingualTextProvider';
import { InputSanitizer } from '../utils/inputSanitizer';

interface HistoryCardProps {
  item: VoiceHistoryItem;
  language: AssistantLanguage;
}

export function HistoryCard({ item, language }: HistoryCardProps) {
  const safeActionUrl = InputSanitizer.sanitizeActionHref(item.actionUrl);
  const timeText = new Date(item.timestampMillis).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
  });

  const badgeColor = item.isError
    ? 'var(--status-error)'
    : item.isOffline
      ? 'var(--status-offline)'
      : 'var(--status-online)';

  const badgeText =
    item.isError && item.isOffline
      ? pick(language, 'Offline', 'ऑफ़लाइन')
      : item.isError
        ? pick(language, 'Error', 'त्रुटि')
        : item.isOffline
          ? pick(language, 'Offline', 'ऑफ़लाइन')
          : pick(language, 'Online AI', 'ऑनलाइन AI');

  return (
    <div
      className="w-full rounded-[18px] p-3.5 shadow-sm"
      style={{
        backgroundColor: 'color-mix(in srgb, var(--md-surface) 88%, transparent)',
      }}
    >
      <div className="flex items-center justify-between gap-2">
        <span
          className="inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-semibold"
          style={{
            backgroundColor: `color-mix(in srgb, ${badgeColor} 14%, transparent)`,
            color: badgeColor,
          }}
        >
          {badgeText}
        </span>
        <span
          className="text-xs font-semibold"
          style={{ color: 'var(--md-on-surface-variant)' }}
        >
          {timeText}
        </span>
      </div>

      <p
        className="mt-2 text-base font-semibold leading-snug"
        style={{ color: 'var(--md-on-surface)' }}
      >
        {item.query}
      </p>

      <p
        className="mt-1 text-sm leading-relaxed"
        style={{
          color: item.isError ? 'var(--status-error)' : 'var(--md-on-surface-variant)',
        }}
      >
        {item.response}
      </p>

      {safeActionUrl && (
        <a
          href={safeActionUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="mt-2 inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-semibold transition-opacity hover:opacity-85"
          style={{
            backgroundColor: 'var(--md-primary-container)',
            color: 'var(--md-on-primary-container)',
          }}
        >
          <ExternalLink className="h-3.5 w-3.5" />
          <span>{item.actionLabel ?? pick(language, 'Open Link', 'लिंक खोलें')}</span>
        </a>
      )}
    </div>
  );
}
