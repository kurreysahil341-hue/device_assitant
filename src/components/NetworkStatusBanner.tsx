import { CloudOff, Globe, Signal, Wifi } from 'lucide-react';
import { AssistantLanguage, AssistantStatus, NetworkState } from '../domain/models';
import { pick } from '../utils/bilingualTextProvider';

interface NetworkStatusBannerProps {
  networkState: NetworkState;
  language: AssistantLanguage;
  onToggleSimulatedOffline: () => void;
}

export function NetworkStatusBanner({
  networkState,
  language,
  onToggleSimulatedOffline,
}: NetworkStatusBannerProps) {
  const isOnline = networkState.hasInternet;

  let label: string;
  if (networkState.hasInternet && networkState.isWifi) {
    label = pick(language, 'Online • Wi-Fi', 'ऑनलाइन • वाई-फाई');
  } else if (networkState.hasInternet && networkState.isMobileData) {
    label = pick(language, 'Online • Mobile Data', 'ऑनलाइन • मोबाइल डेटा');
  } else if (networkState.hasInternet) {
    label = pick(language, 'Online', 'ऑनलाइन');
  } else if (networkState.isConnected) {
    label = pick(language, 'No Internet • Offline Mode', 'इंटरनेट नहीं • ऑफ़लाइन मोड');
  } else {
    label = pick(language, 'Offline Mode', 'ऑफ़लाइन मोड');
  }

  const Icon =
    networkState.hasInternet && networkState.isWifi
      ? Wifi
      : networkState.hasInternet && networkState.isMobileData
        ? Signal
        : networkState.hasInternet
          ? Globe
          : CloudOff;

  return (
    <button
      type="button"
      onClick={onToggleSimulatedOffline}
      title={pick(
        language,
        'Click to toggle simulated Offline Mode',
        'ऑफ़लाइन मोड टेस्ट करने के लिए क्लिक करें'
      )}
      className="inline-flex items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-semibold transition-colors cursor-pointer"
      style={{
        backgroundColor: isOnline
          ? 'color-mix(in srgb, var(--status-online) 16%, transparent)'
          : 'color-mix(in srgb, var(--status-offline) 18%, transparent)',
        color: isOnline ? 'var(--status-online)' : 'var(--status-offline)',
      }}
    >
      <Icon className="h-4 w-4 shrink-0" />
      <span>{label}</span>
    </button>
  );
}

interface AssistantStatusChipProps {
  status: AssistantStatus;
  isOffline: boolean;
  language: AssistantLanguage;
}

export function AssistantStatusChip({
  status,
  isOffline,
  language,
}: AssistantStatusChipProps) {
  let label: string;
  let tint: string;

  switch (status.type) {
    case 'Listening':
      label = pick(language, 'Listening…', 'सुन रहा हूँ…');
      tint = 'var(--md-secondary)';
      break;
    case 'Processing':
      label = pick(language, 'Processing…', 'प्रोसेस कर रहा हूँ…');
      tint = 'var(--md-primary)';
      break;
    case 'Speaking':
      label = pick(language, 'Speaking…', 'बोल रहा हूँ…');
      tint = 'var(--md-tertiary)';
      break;
    case 'Error':
      label = pick(language, 'Attention Needed', 'त्रुटि');
      tint = 'var(--status-error)';
      break;
    case 'Idle':
      if (isOffline) {
        label = pick(language, 'Ready (Offline)', 'तैयार (ऑफ़लाइन)');
        tint = 'var(--status-offline)';
      } else {
        label = pick(language, 'Ready', 'तैयार');
        tint = 'var(--md-primary)';
      }
      break;
  }

  return (
    <span
      className="inline-flex items-center rounded-full px-3.5 py-1.5 text-xs font-semibold"
      style={{
        backgroundColor: `color-mix(in srgb, ${tint} 14%, transparent)`,
        color: tint,
      }}
    >
      {label}
    </span>
  );
}
