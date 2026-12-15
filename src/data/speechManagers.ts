import { AssistantLanguage, LANGUAGE_META } from '../domain/models';
import { WakeWordDetector } from '../domain/wakeWordDetector';
import { pick } from '../utils/bilingualTextProvider';

interface SpeechRecognitionAlternativeLike {
  transcript: string;
}

interface SpeechRecognitionResultLike {
  isFinal: boolean;
  0: SpeechRecognitionAlternativeLike;
}

interface SpeechRecognitionEventLike {
  resultIndex: number;
  results: ArrayLike<SpeechRecognitionResultLike>;
}

interface SpeechRecognitionErrorEventLike {
  error: string;
}

interface SpeechRecognitionLike {
  lang: string;
  interimResults: boolean;
  continuous: boolean;
  maxAlternatives: number;
  onstart: (() => void) | null;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: SpeechRecognitionErrorEventLike) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
}

type SpeechRecognitionCtor = new () => SpeechRecognitionLike;

function getSpeechRecognitionCtor(): SpeechRecognitionCtor | null {
  if (typeof window === 'undefined') return null;
  const win = window as unknown as {
    SpeechRecognition?: SpeechRecognitionCtor;
    webkitSpeechRecognition?: SpeechRecognitionCtor;
  };
  return win.SpeechRecognition ?? win.webkitSpeechRecognition ?? null;
}

export const TextToSpeechManager = {
  isSupported(): boolean {
    return typeof window !== 'undefined' && 'speechSynthesis' in window;
  },

  speak(
    text: string,
    language: AssistantLanguage,
    onStart?: () => void,
    onEnd?: () => void
  ): void {
    if (!this.isSupported() || !text.trim()) {
      onEnd?.();
      return;
    }
    try {
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = LANGUAGE_META[language].speechLocaleTag;
      utterance.onstart = () => onStart?.();
      utterance.onend = () => onEnd?.();
      utterance.onerror = () => onEnd?.();
      window.speechSynthesis.speak(utterance);
    } catch {
      onEnd?.();
    }
  },

  stop(): void {
    if (this.isSupported()) {
      try {
        window.speechSynthesis.cancel();
      } catch {
        // ignore
      }
    }
  },
};

export function playMicActivationChime(): void {
  if (typeof window === 'undefined') return;
  try {
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();
    const now = ctx.currentTime;

    const playTone = (freq: number, startOffset: number, duration: number) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.setValueAtTime(freq, now + startOffset);
      gain.gain.setValueAtTime(0.001, now + startOffset);
      gain.gain.exponentialRampToValueAtTime(0.14, now + startOffset + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.001, now + startOffset + duration);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now + startOffset);
      osc.stop(now + startOffset + duration + 0.01);
    };

    playTone(587.33, 0, 0.09);
    playTone(880, 0.08, 0.13);
    window.setTimeout(() => {
      void ctx.close().catch(() => undefined);
    }, 350);
  } catch {
    // ignore audio errors
  }
}

export interface SpeechCallbacks {
  onReady: () => void;
  onRms: (rmsDb: number) => void;
  onPartial: (text: string) => void;
  onFinal: (text: string) => void;
  onError: (message: string) => void;
  onEnd: () => void;
}

export class WebSpeechController {
  private recognition: SpeechRecognitionLike | null = null;
  private audioContext: AudioContext | null = null;
  private mediaStream: MediaStream | null = null;
  private rafId: number | null = null;
  private finished = false;

  isSupported(): boolean {
    return getSpeechRecognitionCtor() !== null;
  }

  async requestMicPermission(): Promise<boolean> {
    if (!navigator.mediaDevices?.getUserMedia) {
      return false;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      stream.getTracks().forEach((t) => t.stop());
      return true;
    } catch {
      return false;
    }
  }

  async start(language: AssistantLanguage, callbacks: SpeechCallbacks): Promise<void> {
    this.stop();
    this.finished = false;

    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      callbacks.onError(
        pick(
          language,
          'Voice recognition is not supported in this browser. Type a command below or tap a quick suggestion.',
          'इस ब्राउज़र में वॉइस रिकग्निशन उपलब्ध नहीं है। नीचे कमांड लिखें या त्वरित सुझाव चुनें।'
        )
      );
      return;
    }

    // Start Web Audio RMS meter if mic stream is accessible
    try {
      if (navigator.mediaDevices?.getUserMedia) {
        this.mediaStream = await navigator.mediaDevices.getUserMedia({ audio: true });
        this.audioContext = new AudioContext();
        const source = this.audioContext.createMediaStreamSource(this.mediaStream);
        const analyser = this.audioContext.createAnalyser();
        analyser.fftSize = 256;
        source.connect(analyser);
        const buffer = new Uint8Array(analyser.frequencyBinCount);

        const tick = () => {
          if (this.finished) return;
          analyser.getByteTimeDomainData(buffer);
          let sum = 0;
          for (let i = 0; i < buffer.length; i++) {
            const v = (buffer[i] - 128) / 128;
            sum += v * v;
          }
          const rms = Math.sqrt(sum / buffer.length);
          const db = Math.max(0, Math.min(12, rms * 40));
          callbacks.onRms(db);
          this.rafId = window.requestAnimationFrame(tick);
        };
        this.rafId = window.requestAnimationFrame(tick);
      }
    } catch {
      // Fallback: animated waveform still works even without AnalyserNode
    }

    const recognition = new Ctor();
    recognition.lang = LANGUAGE_META[language].speechLocaleTag;
    recognition.interimResults = true;
    recognition.continuous = false;
    recognition.maxAlternatives = 1;

    let latestTranscript = '';

    recognition.onstart = () => {
      callbacks.onReady();
    };

    recognition.onresult = (event) => {
      let interim = '';
      let finalText = '';
      for (let i = 0; i < event.results.length; i++) {
        const res = event.results[i];
        const transcript = res[0]?.transcript ?? '';
        if (res.isFinal) {
          finalText += transcript;
        } else {
          interim += transcript;
        }
      }
      latestTranscript = (finalText || interim).trim();
      if (finalText.trim()) {
        this.finished = true;
        this.cleanupAudio();
        callbacks.onFinal(finalText.trim());
      } else if (interim.trim()) {
        callbacks.onPartial(interim.trim());
      }
    };

    recognition.onerror = (event) => {
      if (this.finished) return;
      this.finished = true;
      this.cleanupAudio();
      const msg =
        event.error === 'not-allowed' || event.error === 'service-not-allowed'
          ? pick(
              language,
              'Microphone permission was denied. Allow microphone access or type a command below.',
              'माइक्रोफ़ोन की अनुमति अस्वीकार की गई। अनुमति दें या नीचे कमांड लिखें।'
            )
          : event.error === 'no-speech'
            ? pick(
                language,
                'No speech was detected. Please try speaking again.',
                'कोई आवाज़ सुनाई नहीं दी। कृपया फिर से बोलें।'
              )
            : pick(
                language,
                'Could not capture voice input. Try again or type a command below.',
                'वॉइस इनपुट नहीं हो सका। फिर से प्रयास करें या नीचे कमांड लिखें।'
              );
      callbacks.onError(msg);
    };

    recognition.onend = () => {
      this.cleanupAudio();
      if (!this.finished) {
        this.finished = true;
        if (latestTranscript) {
          callbacks.onFinal(latestTranscript);
        } else {
          callbacks.onEnd();
        }
      }
    };

    this.recognition = recognition;
    try {
      recognition.start();
    } catch {
      this.cleanupAudio();
      callbacks.onError(
        pick(
          language,
          'Unable to start speech recognition.',
          'स्पीच रिकग्निशन शुरू करने में असमर्थ।'
        )
      );
    }
  }

  stop(): void {
    this.finished = true;
    this.cleanupAudio();
    if (this.recognition) {
      try {
        this.recognition.stop();
      } catch {
        // ignore
      }
      this.recognition = null;
    }
  }

  cancel(): void {
    this.finished = true;
    this.cleanupAudio();
    if (this.recognition) {
      try {
        this.recognition.abort();
      } catch {
        // ignore
      }
      this.recognition = null;
    }
  }

  private cleanupAudio(): void {
    if (this.rafId !== null) {
      window.cancelAnimationFrame(this.rafId);
      this.rafId = null;
    }
    if (this.mediaStream) {
      this.mediaStream.getTracks().forEach((t) => t.stop());
      this.mediaStream = null;
    }
    if (this.audioContext) {
      void this.audioContext.close().catch(() => undefined);
      this.audioContext = null;
    }
  }
}

export class WebWakeWordListener {
  private recognition: SpeechRecognitionLike | null = null;
  private restartTimer: number | null = null;
  private partialWakeTimer: number | null = null;
  private active = false;
  private permissionBlocked = false;

  isSupported(): boolean {
    return getSpeechRecognitionCtor() !== null;
  }

  start(
    language: AssistantLanguage,
    onWakeDetected: (trailingCommand: string) => void,
    onRunningChange?: (running: boolean) => void
  ): void {
    this.stop(onRunningChange);
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor || this.permissionBlocked) {
      onRunningChange?.(false);
      return;
    }

    this.active = true;
    const launch = () => {
      if (!this.active || this.permissionBlocked) {
        onRunningChange?.(false);
        return;
      }

      const recognition = new Ctor();
      recognition.lang = LANGUAGE_META[language].speechLocaleTag;
      recognition.interimResults = true;
      recognition.continuous = true;
      recognition.maxAlternatives = 3;

      recognition.onstart = () => {
        onRunningChange?.(true);
      };

      recognition.onresult = (event) => {
        for (let i = event.resultIndex; i < event.results.length; i++) {
          const res = event.results[i];
          const transcript = (res[0]?.transcript ?? '').trim();
          if (!transcript) continue;

          const match = WakeWordDetector.detect(transcript);
          if (!match.matched) continue;

          if (res.isFinal) {
            this.clearPartialTimer();
            this.stop(onRunningChange);
            onWakeDetected(match.trailingCommand);
            return;
          }

          // Interim match: wait briefly in case the user is finishing an inline command
          this.clearPartialTimer();
          this.partialWakeTimer = window.setTimeout(() => {
            if (!this.active) return;
            this.stop(onRunningChange);
            onWakeDetected(match.trailingCommand);
          }, 650);
        }
      };

      recognition.onerror = (event) => {
        if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
          this.permissionBlocked = true;
          this.stop(onRunningChange);
        }
      };

      recognition.onend = () => {
        this.recognition = null;
        if (this.active && !this.permissionBlocked) {
          this.clearTimer();
          this.restartTimer = window.setTimeout(() => launch(), 450);
        } else {
          onRunningChange?.(false);
        }
      };

      this.recognition = recognition;
      try {
        recognition.start();
      } catch {
        this.recognition = null;
        onRunningChange?.(false);
      }
    };

    launch();
  }

  resetPermissionBlock(): void {
    this.permissionBlocked = false;
  }

  stop(onRunningChange?: (running: boolean) => void): void {
    this.active = false;
    this.clearTimer();
    this.clearPartialTimer();
    if (this.recognition) {
      try {
        this.recognition.abort();
      } catch {
        // ignore
      }
      this.recognition = null;
    }
    onRunningChange?.(false);
  }

  private clearTimer(): void {
    if (this.restartTimer !== null) {
      window.clearTimeout(this.restartTimer);
      this.restartTimer = null;
    }
  }

  private clearPartialTimer(): void {
    if (this.partialWakeTimer !== null) {
      window.clearTimeout(this.partialWakeTimer);
      this.partialWakeTimer = null;
    }
  }
}
