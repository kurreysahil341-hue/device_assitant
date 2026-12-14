import { AudioWaveform, Hourglass, Mic, Square } from 'lucide-react';
import { AssistantStatus } from '../domain/models';

interface AnimatedMicButtonProps {
  status: AssistantStatus;
  onClick: () => void;
}

export function AnimatedMicButton({ status, onClick }: AnimatedMicButtonProps) {
  const isListening = status.type === 'Listening';
  const isProcessing = status.type === 'Processing';
  const isSpeaking = status.type === 'Speaking';

  const rmsBoost =
    status.type === 'Listening' ? 1 + (status.rmsDb / 12) * 0.18 : 1;

  let buttonColor = 'var(--md-primary)';
  if (status.type === 'Listening') buttonColor = '#00B0FF';
  else if (status.type === 'Processing') buttonColor = 'var(--md-secondary)';
  else if (status.type === 'Speaking') buttonColor = 'var(--md-tertiary)';
  else if (status.type === 'Error') buttonColor = '#D32F2F';

  const Icon = isListening
    ? Square
    : isProcessing
      ? Hourglass
      : isSpeaking
        ? AudioWaveform
        : Mic;

  const ariaLabel = isListening
    ? 'Stop listening'
    : isProcessing
      ? 'Processing command'
      : isSpeaking
        ? 'Stop speaking'
        : 'Start voice command';

  return (
    <div className="relative flex h-36 w-36 items-center justify-center">
      {(isListening || isSpeaking) && (
        <div
          className={`pointer-events-none absolute h-32 w-32 rounded-full ${
            isListening ? 'animate-mic-pulse' : 'animate-mic-pulse-speak'
          }`}
          style={{
            background: `radial-gradient(circle, ${buttonColor}6B 0%, ${buttonColor}00 72%)`,
            transform: isListening ? `scale(${rmsBoost})` : undefined,
          }}
        />
      )}

      <button
        type="button"
        onClick={onClick}
        aria-label={ariaLabel}
        className="relative flex h-[92px] w-[92px] items-center justify-center rounded-full text-white shadow-lg transition-all duration-200 hover:brightness-110 active:scale-95 cursor-pointer"
        style={{
          backgroundColor: buttonColor,
          transform: isListening ? `scale(${rmsBoost})` : undefined,
        }}
      >
        <Icon className={isListening ? 'h-8 w-8 fill-current' : 'h-10 w-10'} />
      </button>
    </div>
  );
}
