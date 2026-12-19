import { AssistantLanguage, LANGUAGE_META } from '../domain/models';
import { WakeWordDetector } from '../domain/wakeWordDetector';
import { pick } from '../utils/bilingualTextProvider';

interface SpeechRecognitionAlternativeLike {
  transcript: string;
}

interface SpeechRecognitionResultLike {
  isFinal: boolean;
  length?: number;
  [index: number]: SpeechRecognitionAlternativeLike | undefined;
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
  _safetyTimer: null as number | null,

  isSupported(): boolean {
    return typeof window !== 'undefined' && 'speechSynthesis' in window;
  },

  speak(
    text: string,
    language: AssistantLanguage,
    onStart?: () => void,
    onEnd?: () => void
  ): void {
    this.clearSafetyTimer();
    if (!this.isSupported() || !text.trim()) {
      onEnd?.();
      return;
    }

    let settled = false;
    const finish = () => {
      if (settled) return;
      settled = true;
      this.clearSafetyTimer();
      onEnd?.();
    };

    try {
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = LANGUAGE_META[language].speechLocaleTag;
      utterance.onstart = () => onStart?.();
      utterance.onend = finish;
      utterance.onerror = finish;
      // Fallback in case browser speechSynthesis drops the onend callback
      const estimatedMs = Math.min(9500, Math.max(2400, text.length * 85 + 1500));
      this._safetyTimer = window.setTimeout(finish, estimatedMs);
      window.speechSynthesis.speak(utterance);
    } catch {
      finish();
    }
  },

  stop(): void {
    this.clearSafetyTimer();
    if (this.isSupported()) {
      try {
        window.speechSynthesis.cancel();
      } catch {
        // ignore
      }
    }
  },

  clearSafetyTimer(): void {
    if (this._safetyTimer !== null) {
      window.clearTimeout(this._safetyTimer);
      this._safetyTimer = null;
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
  onError: (message: string, errorCode?: string) => void;
  onEnd: () => void;
}

export class WebSpeechController {
  private recognition: SpeechRecognitionLike | null = null;
  private pulseTimer: number | null = null;
  private startTimer: number | null = null;
  private finished = false;
  private sessionId = 0;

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

  start(language: AssistantLanguage, callbacks: SpeechCallbacks, delayMs = 0): void {
    this.stop();
    this.finished = false;
    const currentSession = ++this.sessionId;

    const launch = () => {
      if (this.finished || currentSession !== this.sessionId) return;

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

      const recognition = new Ctor();
      recognition.lang = LANGUAGE_META[language].speechLocaleTag;
      recognition.interimResults = true;
      recognition.continuous = false;
      recognition.maxAlternatives = 3;

      let latestTranscript = '';
      let phase = 0;

      // Drive visual RMS meter without opening a competing getUserMedia stream
      // (a concurrent getUserMedia capture blocks Web SpeechRecognition on Android Chrome)
      this.pulseTimer = window.setInterval(() => {
        if (this.finished || currentSession !== this.sessionId) return;
        phase += 0.65;
        const level = latestTranscript ? 6 + Math.sin(phase) * 4 : 2.5 + Math.sin(phase) * 1.5;
        callbacks.onRms(Math.max(0.5, Math.min(12, level)));
      }, 90);

      recognition.onstart = () => {
        if (currentSession !== this.sessionId) return;
        callbacks.onReady();
      };

      recognition.onresult = (event) => {
        if (this.finished || currentSession !== this.sessionId) return;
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
          this.cleanupTimers();
          callbacks.onFinal(finalText.trim());
        } else if (interim.trim()) {
          callbacks.onPartial(interim.trim());
          callbacks.onRms(9.5);
        }
      };

      recognition.onerror = (event) => {
        if (this.finished || currentSession !== this.sessionId) return;
        if (event.error === 'aborted') {
          this.finished = true;
          this.cleanupTimers();
          callbacks.onEnd();
          return;
        }
        this.finished = true;
        this.cleanupTimers();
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
        callbacks.onError(msg, event.error);
      };

      recognition.onend = () => {
        if (currentSession !== this.sessionId) return;
        this.cleanupTimers();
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
        this.cleanupTimers();
        if (!this.finished && currentSession === this.sessionId) {
          this.finished = true;
          callbacks.onError(
            pick(
              language,
              'Unable to start speech recognition.',
              'स्पीच रिकग्निशन शुरू करने में असमर्थ।'
            )
          );
        }
      }
    };

    if (delayMs > 0) {
      this.startTimer = window.setTimeout(launch, delayMs);
    } else {
      launch();
    }
  }

  stop(): void {
    this.sessionId++;
    this.finished = true;
    this.cleanupTimers();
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
    this.sessionId++;
    this.finished = true;
    this.cleanupTimers();
    if (this.recognition) {
      try {
        this.recognition.abort();
      } catch {
        // ignore
      }
      this.recognition = null;
    }
  }

  private cleanupTimers(): void {
    if (this.pulseTimer !== null) {
      window.clearInterval(this.pulseTimer);
      this.pulseTimer = null;
    }
    if (this.startTimer !== null) {
      window.clearTimeout(this.startTimer);
      this.startTimer = null;
    }
  }
}

export class WebWakeWordListener {
  private recognition: SpeechRecognitionLike | null = null;
  private restartTimer: number | null = null;
  private partialWakeTimer: number | null = null;
  private pendingWake: { trailingCommand: string } | null = null;
  private active = false;
  private permissionBlocked = false;
  private instanceSeq = 0;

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

      const mySeq = ++this.instanceSeq;
      this.pendingWake = null;
      const recognition = new Ctor();
      recognition.lang = LANGUAGE_META[language].speechLocaleTag;
      recognition.interimResults = true;
      recognition.continuous = true;
      recognition.maxAlternatives = 3;

      recognition.onstart = () => {
        if (!this.active || mySeq !== this.instanceSeq) return;
        onRunningChange?.(true);
      };

      recognition.onresult = (event) => {
        if (!this.active || mySeq !== this.instanceSeq) return;
        for (let i = event.resultIndex; i < event.results.length; i++) {
          const res = event.results[i];
          const altCount = Math.max(1, res.length ?? 1);
          let matchedWake: { trailingCommand: string } | null = null;

          for (let alt = 0; alt < altCount; alt++) {
            const candidate = (res[alt]?.transcript ?? '').trim();
            if (!candidate) continue;
            const match = WakeWordDetector.detect(candidate);
            if (match.matched) {
              matchedWake = match;
              break;
            }
          }

          if (!matchedWake) continue;

          if (res.isFinal) {
            this.pendingWake = null;
            this.clearPartialTimer();
            this.stop(onRunningChange);
            onWakeDetected(matchedWake.trailingCommand);
            return;
          }

          this.clearPartialTimer();
          this.pendingWake = { trailingCommand: matchedWake.trailingCommand };
          const waitMs = matchedWake.trailingCommand ? 520 : 260;
          this.partialWakeTimer = window.setTimeout(() => {
            if (!this.active || mySeq !== this.instanceSeq) return;
            const captured = this.pendingWake?.trailingCommand ?? '';
            this.pendingWake = null;
            this.stop(onRunningChange);
            onWakeDetected(captured);
          }, waitMs);
        }
      };

      recognition.onerror = (event) => {
        if (mySeq !== this.instanceSeq) return;
        if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
          this.pendingWake = null;
          this.permissionBlocked = true;
          this.stop(onRunningChange);
          return;
        }
        if (
          this.pendingWake &&
          (event.error === 'no-speech' || event.error === 'aborted' || event.error === 'audio-capture')
        ) {
          const captured = this.pendingWake.trailingCommand;
          this.pendingWake = null;
          this.stop(onRunningChange);
          onWakeDetected(captured);
        }
      };

      recognition.onend = () => {
        if (mySeq !== this.instanceSeq) return;
        this.recognition = null;
        if (this.pendingWake) {
          const captured = this.pendingWake.trailingCommand;
          this.pendingWake = null;
          this.stop(onRunningChange);
          onWakeDetected(captured);
          return;
        }
        if (this.active && !this.permissionBlocked) {
          this.clearTimer();
          this.restartTimer = window.setTimeout(() => launch(), 150);
        } else {
          onRunningChange?.(false);
        }
      };

      this.recognition = recognition;
      try {
        recognition.start();
      } catch {
        this.recognition = null;
        if (this.active && !this.permissionBlocked) {
          this.clearTimer();
          this.restartTimer = window.setTimeout(() => launch(), 400);
        } else {
          onRunningChange?.(false);
        }
      }
    };

    // Slight delay lets any previous SpeechRecognition.abort() release the browser mic cleanly
    this.restartTimer = window.setTimeout(() => launch(), 120);
  }

  resetPermissionBlock(): void {
    this.permissionBlocked = false;
  }

  stop(onRunningChange?: (running: boolean) => void): void {
    this.active = false;
    this.instanceSeq++;
    this.pendingWake = null;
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
