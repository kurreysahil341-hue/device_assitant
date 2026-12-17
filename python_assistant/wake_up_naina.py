"""
Naina Wake-Up Mode Voice Assistant (Python)
-------------------------------------------
Fast standby wake-word listener ("Hey Naina" / "हे नैना") with bilingual
English + Hindi/Hinglish offline commands, TTS, interrupt/sleep handling,
and optional Gemini API replies via GEMINI_API_KEY environment variable.
"""

from __future__ import annotations

import datetime
import os
import platform
import re
import socket
import subprocess
import sys
import threading
import time
from typing import Optional

try:
    import speech_recognition as sr
except ImportError as exc:  # pragma: no cover
    raise SystemExit(
        "Missing dependency 'SpeechRecognition'. Install via: pip install -r requirements.txt"
    ) from exc

try:
    import pyttsx3
except ImportError:
    pyttsx3 = None  # Graceful fallback to console print if TTS engine unavailable

try:
    from google import genai
except ImportError:
    genai = None


# Fast bilingual wake-word pattern (handles ASCII & Devanagari word boundaries)
WAKE_PATTERN = re.compile(
    r"(?i)(?:^|[\s,.:!?।])"
    r"(?:hey\s+naina|hi\s+naina|ok\s+naina|hello\s+naina|naina|"
    r"hey\s+nina|hey\s+nayna|hey\s+neha|hey\s+nana|"
    r"हे\s*नैना|हाय\s*नैना|ओके\s*नैना|नैना|अरे\s*नैना)"
    r"(?=$|[\s,.:!?।])"
)

INTERRUPT_PATTERN = re.compile(
    r"(?i)(?:^|[\s,.:!?।])(nahi\s+nahi|na\s+na|ruko|band\s+karo|stop|cancel|नहीं\s*नहीं|रुको)(?=$|[\s,.:!?।])"
)
SLEEP_PATTERN = re.compile(
    r"(?i)(?:band\s+ho\s+ja|chup\s+ho\s+ja|so\s+ja|sleep|बंद\s*हो\s*जा|चुप\s*हो\s*जा)"
)
WAKE_ON_PATTERN = re.compile(
    r"(?i)(?:on\s+ho\s+ja|chalu\s+ho\s+ja|wake\s+up|utho|ऑन\s*हो\s*जा|चालू\s*हो\s*जा)"
)


class NainaWakeAssistant:
    def __init__(self) -> None:
        self.wake_up_mode: bool = True
        self.is_sleeping: bool = False
        self.running: bool = True
        self._tts_lock = threading.Lock()
        self._speaking_event = threading.Event()

        self.recognizer = sr.Recognizer()
        # Tuned for rapid wake-word pickup with minimal post-speech delay
        self.recognizer.dynamic_energy_threshold = True
        self.recognizer.energy_threshold = 280
        self.recognizer.pause_threshold = 0.55
        self.recognizer.non_speaking_duration = 0.35

        self.tts_engine = pyttsx3.init() if pyttsx3 is not None else None
        if self.tts_engine is not None:
            self.tts_engine.setProperty("rate", 168)

        api_key = os.getenv("GEMINI_API_KEY", "").strip()
        self.gemini_client = (
            genai.Client(api_key=api_key) if (genai is not None and api_key) else None
        )

    def play_activation_chime(self) -> None:
        """Plays a crisp short activation chime when Wake-Up Mode triggers."""
        if platform.system() == "Windows":
            try:
                import winsound

                winsound.Beep(880, 90)
                winsound.Beep(1175, 110)
                return
            except Exception:
                pass
        sys.stdout.write("\a")
        sys.stdout.flush()

    def speak(self, text: str) -> None:
        print(f"[Naina]: {text}")
        if self.tts_engine is None:
            return
        with self._tts_lock:
            self._speaking_event.set()
            try:
                self.tts_engine.say(text)
                self.tts_engine.runAndWait()
            finally:
                self._speaking_event.clear()

    def set_wake_up_mode(self, enabled: bool) -> None:
        """Toggle Wake-Up Mode ON/OFF immediately clearing any sleep lock."""
        self.wake_up_mode = enabled
        if enabled:
            self.is_sleeping = False
            self.play_activation_chime()
            print("[Mode]: Wake-Up Mode ON — Hey Naina active.")
            self.speak("Wake-Up Mode on hai. Hey Naina boliye.")
        else:
            print("[Mode]: Wake-Up Mode OFF.")
            self.speak("Wake-Up Mode band kar diya.")

    def parse_wake_word(self, transcript: str) -> Optional[str]:
        """Returns trailing command ('' if bare wake phrase) or None if not matched."""
        match = WAKE_PATTERN.search(transcript or "")
        if not match:
            return None
        trailing = transcript[match.end() :].strip(" ,.:!?।")
        return trailing

    def has_internet(self) -> bool:
        try:
            with socket.create_connection(("8.8.8.8", 53), timeout=1.5):
                return True
        except OSError:
            return False

    def open_app_or_site(self, target: str) -> str:
        t = target.lower()
        system = platform.system()
        if "youtube" in t or "यूट्यूब" in t:
            self._open_url("https://www.youtube.com")
            return "YouTube khol rahi hoon."
        if "google" in t or "गूगल" in t:
            self._open_url("https://www.google.com")
            return "Google khol rahi hoon."
        if "calculator" in t or "कैलकुलेटर" in t:
            cmd = "calc" if system == "Windows" else ("open -a Calculator" if system == "Darwin" else "gnome-calculator")
            subprocess.Popen(cmd.split(), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return "Calculator khol rahi hoon."
        return f"{target} kholne ki koshish ki."

    def _open_url(self, url: str) -> None:
        import webbrowser

        webbrowser.open(url)

    def handle_command(self, raw_command: str) -> None:
        text = raw_command.strip()
        if not text:
            return

        print(f"[User]: {text}")

        if INTERRUPT_PATTERN.search(text):
            self.speak("Kya hua yaar, kya karun?")
            return

        if SLEEP_PATTERN.search(text):
            self.is_sleeping = True
            self.speak("Theek hai, main chup ho rahi hoon. Bulane ke liye Hey Naina on ho ja boliye.")
            return

        if WAKE_ON_PATTERN.search(text):
            self.is_sleeping = False
            self.play_activation_chime()
            self.speak("Haanji, main wapas active hoon. Boliye kya kaam hai?")
            return

        lower = text.lower()
        if any(k in lower for k in ("time", "samay", "baje", "समय", "बजे")):
            now = datetime.datetime.now().strftime("%I:%M %p")
            self.speak(f"Abhi {now} baje hain.")
            return

        if any(k in lower for k in ("date", "tarikh", "din", "तारीख", "आज")):
            today = datetime.datetime.now().strftime("%A, %d %B %Y")
            self.speak(f"Aaj {today} hai.")
            return

        if any(k in lower for k in ("open ", "kholo", "chalu karo", "खोलो", "चालू करो")):
            self.speak(self.open_app_or_site(text))
            return

        if self.gemini_client is not None and self.has_internet():
            try:
                response = self.gemini_client.models.generate_content(
                    model="gemini-2.5-flash",
                    contents=(
                        "You are Naina, a helpful bilingual Hindi/English voice assistant. "
                        "Reply naturally in 1-2 short sentences.\nUser: " + text
                    ),
                )
                reply = (response.text or "").strip()
                if reply:
                    self.speak(reply)
                    return
            except Exception as exc:
                print(f"[Gemini Warning]: {exc}")

        self.speak("Samajh gayi. Offline mode mein time, date ya YouTube/Calculator kholne ko boliye.")

    def _listen_once(self, mic: sr.Microphone, phrase_limit: float, timeout: float = 3.0) -> str:
        audio = self.recognizer.listen(mic, timeout=timeout, phrase_time_limit=phrase_limit)
        try:
            # Hindi-India captures Hinglish & English well too
            return self.recognizer.recognize_google(audio, language="en-IN")
        except sr.UnknownValueError:
            return ""
        except sr.RequestError:
            return ""

    def run(self) -> None:
        mic = sr.Microphone()
        with mic as source:
            print("[Mic]: Ambient noise calibrate ho raha hai (1s)...")
            self.recognizer.adjust_for_ambient_noise(source, duration=0.8)

        self.play_activation_chime()
        self.speak("Wake-Up Mode chalu hai. Hey Naina boliye.")

        while self.running:
            if not self.wake_up_mode or self._speaking_event.is_set():
                time.sleep(0.1)
                continue

            try:
                with mic as source:
                    # Short 2.8s window avoids delayed triggers when user only says "Hey Naina"
                    transcript = self._listen_once(source, phrase_limit=2.8, timeout=2.5)
                    if not transcript:
                        continue

                    trailing = self.parse_wake_word(transcript)
                    if trailing is None:
                        continue

                    if self.is_sleeping and not WAKE_ON_PATTERN.search(trailing):
                        continue

                    self.is_sleeping = False
                    self.play_activation_chime()

                    if trailing:
                        self.handle_command(trailing)
                    else:
                        self.speak("Haanji, sun rahi hoon.")
                        follow_up = self._listen_once(source, phrase_limit=6.0, timeout=4.5)
                        if follow_up:
                            self.handle_command(follow_up)

            except sr.WaitTimeoutError:
                # Minimal 80ms gap keeps standby hot without blind spots
                time.sleep(0.08)
            except KeyboardInterrupt:
                self.running = False
            except Exception as exc:
                print(f"[Listener Retry]: {exc}")
                time.sleep(0.15)


def _console_toggle_loop(assistant: NainaWakeAssistant) -> None:
    print("Commands: 'on' = Wake-Up Mode ON, 'off' = OFF, 'q' = Quit")
    while assistant.running:
        try:
            cmd = input().strip().lower()
        except EOFError:
            break
        if cmd == "on":
            assistant.set_wake_up_mode(True)
        elif cmd == "off":
            assistant.set_wake_up_mode(False)
        elif cmd in ("q", "quit", "exit"):
            assistant.running = False
            break


if __name__ == "__main__":
    assistant = NainaWakeAssistant()
    threading.Thread(target=_console_toggle_loop, args=(assistant,), daemon=True).start()
    assistant.run()
