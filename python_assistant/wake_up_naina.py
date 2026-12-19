"""
Naina Fast Wake-Up Voice Assistant (Python)
-------------------------------------------
• Opens the microphone ONCE via persistent background listening (no repeated
  ON/OFF mic flapping!).
• Stays actively listening for 1 full hour (3600s) once started or awakened,
  until the timer finishes OR you click the dedicated "Stop / बंद करें" button.
• Executes commands on a background worker thread so recognition stays fast.
• Includes a clean desktop control window (Tkinter) with Start (1 Hr) & Stop
  buttons plus live countdown timer, with automatic CLI fallback (--cli).
• Optional Gemini API replies via GEMINI_API_KEY environment variable.
"""

from __future__ import annotations

import datetime
import os
import platform
import queue
import re
import socket
import subprocess
import sys
import threading
import time
import webbrowser
from typing import Callable, Optional

try:
    import speech_recognition as sr
except ImportError as exc:  # pragma: no cover
    raise SystemExit(
        "Missing dependency 'SpeechRecognition'. Install via: pip install -r requirements.txt"
    ) from exc

try:
    import pyttsx3
except ImportError:
    pyttsx3 = None

try:
    from google import genai
except ImportError:
    genai = None


# 1 hour continuous stay-active session duration
SESSION_DURATION_SECONDS: int = 60 * 60
MAX_COMMAND_LENGTH: int = 500
MAX_RESPONSE_LENGTH: int = 600
MAX_GUI_LOG_LINES: int = 400

_ZERO_WIDTH_RE = re.compile(r"[\u200B-\u200D\uFEFF]")
_CONTROL_CHARS_RE = re.compile(r"[\x00-\x1F\x7F]")
_MULTI_SPACE_RE = re.compile(r"\s+")

ALLOWED_WEB_SITES: dict[str, tuple[str, str]] = {
    "youtube": ("https://www.youtube.com", "YouTube khol rahi hoon."),
    "यूट्यूब": ("https://www.youtube.com", "YouTube khol rahi hoon."),
    "google": ("https://www.google.com", "Google khol rahi hoon."),
    "गूगल": ("https://www.google.com", "Google khol rahi hoon."),
    "whatsapp": ("https://web.whatsapp.com", "WhatsApp khol rahi hoon."),
    "व्हाट्सएप": ("https://web.whatsapp.com", "WhatsApp khol rahi hoon."),
}


def sanitize_text(raw: str, max_len: int = MAX_COMMAND_LENGTH) -> str:
    """Strips invisible/control characters, normalizes whitespace, and enforces max length."""
    cleaned = _ZERO_WIDTH_RE.sub("", raw or "")
    cleaned = _CONTROL_CHARS_RE.sub(" ", cleaned)
    cleaned = _MULTI_SPACE_RE.sub(" ", cleaned).strip()
    return cleaned[:max_len]

# Fast bilingual wake-word pattern (handles ASCII & Devanagari word boundaries)
WAKE_PATTERN = re.compile(
    r"(?i)(?:^|[\s,.:!?।])"
    r"(?:hey\s+naina|hi\s+naina|ok\s+naina|hello\s+naina|naina|"
    r"hey\s+nina|hey\s+nayna|hey\s+neha|hey\s+nana|"
    r"हे\s*नैना|हाय\s*नैना|ओके\s*नैना|नैना|अरे\s*नैना)"
    r"(?=$|[\s,.:!?।])"
)

INTERRUPT_PATTERN = re.compile(
    r"(?i)(?:^|[\s,.:!?।])"
    r"(?:nahi\s+nahi|na\s+na|ruko|stop|cancel|नहीं\s*नहीं|रुको)"
    r"(?=$|[\s,.:!?।])"
)
FULL_STOP_PATTERN = re.compile(
    r"(?i)(?:poora\s+band\s+karo|app\s+band\s+karo|band\s+kar\s+do|"
    r"exit\s+naina|quit\s+naina|shut\s+down|पूरा\s*बंद\s*करो|बंद\s*कर\s*दो)"
)
SLEEP_PATTERN = re.compile(
    r"(?i)(?:band\s+ho\s+ja|chup\s+ho\s+ja|so\s+ja|sleep|बंद\s*हो\s*जा|चुप\s*हो\s*जा)"
)
WAKE_ON_PATTERN = re.compile(
    r"(?i)(?:on\s+ho\s+ja|chalu\s+ho\s+ja|wake\s+up|utho|ऑन\s*हो\s*जा|चालू\s*हो\s*जा)"
)


def format_countdown(seconds_left: float) -> str:
    """Formats remaining session seconds as HH:MM:SS or MM:SS."""
    total = max(0, int(seconds_left))
    hours, rem = divmod(total, 3600)
    minutes, secs = divmod(rem, 60)
    if hours > 0:
        return f"{hours:02d}:{minutes:02d}:{secs:02d}"
    return f"{minutes:02d}:{secs:02d}"


class NainaWakeAssistant:
    """Persistent, fast, non-flapping voice assistant with a 1-hour active session."""

    def __init__(
        self,
        on_status: Optional[Callable[[str, str], None]] = None,
        on_log: Optional[Callable[[str], None]] = None,
    ) -> None:
        self._on_status = on_status
        self._on_log = on_log

        self._state_lock = threading.Lock()
        self.running: bool = True
        self.wake_up_mode: bool = False
        self.is_sleeping: bool = False
        self.session_until: float = 0.0
        self.language: str = "en-IN"

        # Persistent background audio listener handle (opened once, no mic flapping!)
        self._stop_bg_listener: Optional[Callable[[bool], None]] = None
        self._mic: Optional[sr.Microphone] = None
        self._audio_queue: "queue.Queue[sr.AudioData]" = queue.Queue(maxsize=12)
        self._command_queue: "queue.Queue[str]" = queue.Queue(maxsize=16)

        # Dedicated TTS worker so speaking never freezes recognition loop
        self._speaking_event = threading.Event()
        self._tts_lock = threading.Lock()
        self._tts_engine = None
        if pyttsx3 is not None:
            try:
                self._tts_engine = pyttsx3.init()
                self._tts_engine.setProperty("rate", 172)
            except Exception:
                self._tts_engine = None

        self.recognizer = sr.Recognizer()
        # Tuned for quick pickup + zero hanging
        self.recognizer.dynamic_energy_threshold = True
        self.recognizer.energy_threshold = 260
        self.recognizer.pause_threshold = 0.50
        self.recognizer.non_speaking_duration = 0.30

        api_key = os.getenv("GEMINI_API_KEY", "").strip()
        self.gemini_client = (
            genai.Client(api_key=api_key) if (genai is not None and api_key) else None
        )

        # Start persistent recognition + command worker threads once
        self._stt_thread = threading.Thread(target=self._stt_worker, daemon=True)
        self._cmd_thread = threading.Thread(target=self._command_worker, daemon=True)
        self._stt_thread.start()
        self._cmd_thread.start()

    # ---------- Helpers ----------

    def _log(self, message: str) -> None:
        safe_msg = sanitize_text(str(message), max_len=MAX_RESPONSE_LENGTH)
        print(safe_msg)
        if self._on_log:
            try:
                self._on_log(safe_msg)
            except Exception:
                pass

    def _emit_status(self, state_key: str, label: str) -> None:
        if self._on_status:
            try:
                self._on_status(state_key, label)
            except Exception:
                pass

    def remaining_seconds(self) -> float:
        with self._state_lock:
            if not self.wake_up_mode or self.session_until <= 0:
                return 0.0
            return max(0.0, self.session_until - time.monotonic())

    def is_session_active(self) -> bool:
        return self.remaining_seconds() > 0.0

    def play_activation_chime(self) -> None:
        """Crisp short activation tone played in background so it never stalls mic."""
        def _tone() -> None:
            if platform.system() == "Windows":
                try:
                    import winsound

                    winsound.Beep(880, 75)
                    winsound.Beep(1175, 95)
                    return
                except Exception:
                    pass
            sys.stdout.write("\a")
            sys.stdout.flush()

        threading.Thread(target=_tone, daemon=True).start()

    def stop_speaking(self) -> None:
        if self._tts_engine is not None:
            try:
                self._tts_engine.stop()
            except Exception:
                pass
        self._speaking_event.clear()

    def speak(self, text: str) -> None:
        safe_text = sanitize_text(text, max_len=MAX_RESPONSE_LENGTH)
        self._log(f"[Naina]: {safe_text}")
        if self._tts_engine is None:
            return
        with self._tts_lock:
            self._speaking_event.set()
            try:
                self._tts_engine.say(safe_text)
                self._tts_engine.runAndWait()
            except Exception:
                pass
            finally:
                # Tiny guard so Naina doesn't transcribe the tail of her own voice
                time.sleep(0.18)
                self._speaking_event.clear()

    # ---------- Start (1-Hour Stay Active) / Stop Controls ----------

    def start_one_hour_session(self, duration_seconds: int = SESSION_DURATION_SECONDS) -> None:
        """Starts listening continuously for 1 hour without flapping until stopped."""
        with self._state_lock:
            self.wake_up_mode = True
            self.is_sleeping = False
            self.session_until = time.monotonic() + duration_seconds

        self.play_activation_chime()
        self._ensure_background_mic()
        countdown = format_countdown(duration_seconds)
        self._emit_status("active", f"ACTIVE • {countdown} baki")
        self._log(f"[Mode]: Chalu! Ab {countdown} tak bina band hue sunegi.")
        threading.Thread(
            target=self.speak,
            args=("Chalu ho gayi. Ek ghante tak active rahungi. Boliye kya kaam hai?",),
            daemon=True,
        ).start()

    def stop_session(self, speak_goodbye: bool = True) -> None:
        """Explicit Stop / Band Karo button handler: stops mic & TTS cleanly."""
        with self._state_lock:
            was_on = self.wake_up_mode
            self.wake_up_mode = False
            self.is_sleeping = False
            self.session_until = 0.0

        self.stop_speaking()
        self._stop_background_mic()
        self._drain_queues()
        self._emit_status("stopped", "Band (Stopped)")
        if was_on:
            self._log("[Mode]: Band kar diya gaya. Dobara Start dabane par chalegi.")
            if speak_goodbye:
                threading.Thread(
                    target=self.speak,
                    args=("Theek hai, band kar diya.",),
                    daemon=True,
                ).start()

    def shutdown(self) -> None:
        """Stops all threads cleanly when closing the program."""
        self.running = False
        self.stop_session(speak_goodbye=False)

    def _drain_queues(self) -> None:
        for q in (self._audio_queue, self._command_queue):
            while True:
                try:
                    q.get_nowait()
                except queue.Empty:
                    break

    # ---------- Persistent Single-Stream Microphone ----------

    def _ensure_background_mic(self) -> None:
        if self._stop_bg_listener is not None:
            return
        try:
            if self._mic is None:
                self._mic = sr.Microphone()
            with self._mic as source:
                self._log("[Mic]: Fast calibration (0.45s)...")
                self.recognizer.adjust_for_ambient_noise(source, duration=0.45)

            # listen_in_background keeps the PyAudio stream open ONCE continuously!
            self._stop_bg_listener = self.recognizer.listen_in_background(
                self._mic,
                self._on_audio_chunk,
                phrase_time_limit=4.5,
            )
            self._log("[Mic]: Continuous listener active (no ON/OFF restart).")
        except Exception as exc:
            self._log(f"[Mic Error]: {exc}")
            self._emit_status("error", f"Mic error: {exc}")

    def _stop_background_mic(self) -> None:
        stopper = self._stop_bg_listener
        self._stop_bg_listener = None
        if stopper is not None:
            try:
                stopper(wait_for_stop=False)
            except Exception:
                pass

    def _on_audio_chunk(self, _recognizer: sr.Recognizer, audio: sr.AudioData) -> None:
        if not self.running or not self.wake_up_mode:
            return
        if self._speaking_event.is_set():
            return
        try:
            self._audio_queue.put_nowait(audio)
        except queue.Full:
            # Drop oldest audio frame so we always react to latest voice fast
            try:
                self._audio_queue.get_nowait()
                self._audio_queue.put_nowait(audio)
            except queue.Empty:
                pass

    # ---------- Fast STT & Command Workers ----------

    def _stt_worker(self) -> None:
        while self.running:
            # Check 1-hour expiry smoothly
            if self.wake_up_mode and self.session_until > 0 and time.monotonic() >= self.session_until:
                self._log("[Timer]: 1 ghanta poora hua — session auto-stop.")
                self.stop_session(speak_goodbye=True)
                continue

            try:
                audio = self._audio_queue.get(timeout=0.25)
            except queue.Empty:
                continue

            if not self.wake_up_mode:
                continue

            transcript = self._transcribe_fast(audio)
            if not transcript:
                continue

            self._handle_transcript(transcript)

    def _transcribe_fast(self, audio: sr.AudioData) -> str:
        try:
            return self.recognizer.recognize_google(audio, language=self.language).strip()
        except (sr.UnknownValueError, sr.RequestError):
            return ""
        except Exception:
            return ""

    def _handle_transcript(self, transcript: str) -> None:
        match = WAKE_PATTERN.search(transcript)
        has_wake = match is not None
        trailing = transcript[match.end() :].strip(" ,.:!?।") if match else ""

        if FULL_STOP_PATTERN.search(transcript):
            self._log(f"[User]: {transcript}")
            self.stop_session(speak_goodbye=True)
            return

        if self.is_sleeping:
            if not has_wake or SLEEP_PATTERN.search(trailing):
                return
            with self._state_lock:
                self.is_sleeping = False
                self.session_until = time.monotonic() + SESSION_DURATION_SECONDS
            self.play_activation_chime()
            if trailing:
                self.enqueue_command(trailing)
            else:
                threading.Thread(target=self.speak, args=("Haanji, wapas active hoon.",), daemon=True).start()
            return

        # While the 1-hour session is active, accept direct commands immediately
        # without requiring the user to repeat "Hey Naina" every sentence!
        if self.is_session_active():
            cmd_text = trailing if has_wake else transcript
            if not cmd_text:
                self.play_activation_chime()
                threading.Thread(target=self.speak, args=("Haanji, sun rahi hoon.",), daemon=True).start()
                return
            self.enqueue_command(cmd_text)
            return

        if has_wake:
            with self._state_lock:
                self.session_until = time.monotonic() + SESSION_DURATION_SECONDS
            self.play_activation_chime()
            if trailing:
                self.enqueue_command(trailing)
            else:
                threading.Thread(target=self.speak, args=("Haanji, sun rahi hoon.",), daemon=True).start()

    def enqueue_command(self, text: str) -> None:
        cleaned = sanitize_text(text, max_len=MAX_COMMAND_LENGTH)
        if not cleaned:
            return
        try:
            self._command_queue.put_nowait(cleaned)
        except queue.Full:
            pass

    def _command_worker(self) -> None:
        while self.running:
            try:
                cmd = self._command_queue.get(timeout=0.25)
            except queue.Empty:
                continue
            self.handle_command(cmd)

    # ---------- Command Execution ----------

    def has_internet(self) -> bool:
        try:
            with socket.create_connection(("8.8.8.8", 53), timeout=1.2):
                return True
        except OSError:
            return False

    def open_app_or_site(self, target: str) -> str:
        t = sanitize_text(target, max_len=120).lower()
        system = platform.system()
        for keyword, (url, reply) in ALLOWED_WEB_SITES.items():
            if keyword in t:
                webbrowser.open(url, new=2, autoraise=True)
                return reply
        if "calculator" in t or "कैलकुलेटर" in t:
            cmd = (
                ["calc"]
                if system == "Windows"
                else (["open", "-a", "Calculator"] if system == "Darwin" else ["gnome-calculator"])
            )
            subprocess.Popen(cmd, shell=False, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return "Calculator khol rahi hoon."
        return "Sirf safe apps (YouTube, Google, WhatsApp, Calculator) kholne ki anumati hai."

    def handle_command(self, raw_command: str) -> None:
        text = sanitize_text(raw_command, max_len=MAX_COMMAND_LENGTH)
        if not text:
            return

        self._log(f"[User]: {text}")

        if FULL_STOP_PATTERN.search(text):
            self.stop_session(speak_goodbye=True)
            return

        if INTERRUPT_PATTERN.search(text):
            self.stop_speaking()
            self.speak("Kya hua yaar, kya karun?")
            return

        if SLEEP_PATTERN.search(text):
            with self._state_lock:
                self.is_sleeping = True
            self.stop_speaking()
            self.speak("Theek hai, chup ho rahi hoon. Bulane ke liye Hey Naina boliye.")
            return

        if WAKE_ON_PATTERN.search(text):
            with self._state_lock:
                self.is_sleeping = False
                self.session_until = time.monotonic() + SESSION_DURATION_SECONDS
            self.play_activation_chime()
            self.speak("Haanji, active hoon. 1 ghante tak sun rahi hoon.")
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

        if any(k in lower for k in ("internet", "network", "wifi", "नेट", "इंटरनेट")):
            msg = "Internet chalu hai." if self.has_internet() else "Abhi offline hoon."
            self.speak(msg)
            return

        if any(k in lower for k in ("open ", "kholo", "chalu karo", "खोलो", "चालू करो")):
            self.speak(self.open_app_or_site(text))
            return

        if self.gemini_client is not None and self.has_internet():
            try:
                response = self.gemini_client.models.generate_content(
                    model="gemini-2.5-flash",
                    contents=(
                        "You are Naina, a fast bilingual Hindi/English voice assistant. "
                        "Reply naturally in 1 short sentence.\nUser: " + text
                    ),
                )
                reply = sanitize_text(response.text or "", max_len=MAX_RESPONSE_LENGTH)
                if reply:
                    self.speak(reply)
                    return
            except Exception:
                # Avoid logging raw SDK exceptions that could include request metadata or keys
                self._log("[Gemini Warning]: Abhi online AI jawab nahi mil saka.")

        self.speak("Samajh gayi. Time, date, internet ya YouTube/WhatsApp/Calculator kholne ko boliye.")


# ---------- Clean Desktop Control Panel with Start (1 Hr) & Stop Buttons ----------

def run_gui() -> None:
    import tkinter as tk
    from tkinter import scrolledtext

    root = tk.Tk()
    root.title("Naina Voice Assistant (1-Hour Active Mode)")
    root.geometry("460x420")
    root.configure(bg="#0f172a")

    status_var = tk.StringVar(value="Band (Stopped)")
    timer_var = tk.StringVar(value="00:00")

    def on_status(state_key: str, label: str) -> None:
        def _update() -> None:
            status_var.set(label)
            if state_key == "active":
                status_label.configure(fg="#34d399")
            elif state_key == "error":
                status_label.configure(fg="#f87171")
            else:
                status_label.configure(fg="#94a3b8")

        root.after(0, _update)

    def on_log(msg: str) -> None:
        def _append() -> None:
            log_box.configure(state="normal")
            log_box.insert(tk.END, msg + "\n")
            line_count = int(log_box.index("end-1c").split(".")[0])
            if line_count > MAX_GUI_LOG_LINES:
                log_box.delete("1.0", f"{line_count - MAX_GUI_LOG_LINES + 1}.0")
            log_box.see(tk.END)
            log_box.configure(state="disabled")

        root.after(0, _append)

    assistant = NainaWakeAssistant(on_status=on_status, on_log=on_log)

    tk.Label(
        root,
        text="Naina Voice Assistant",
        font=("Segoe UI", 16, "bold"),
        bg="#0f172a",
        fg="#f8fafc",
    ).pack(pady=(14, 2))

    status_label = tk.Label(
        root,
        textvariable=status_var,
        font=("Segoe UI", 11, "bold"),
        bg="#0f172a",
        fg="#94a3b8",
    )
    status_label.pack()

    tk.Label(
        root,
        textvariable=timer_var,
        font=("Consolas", 22, "bold"),
        bg="#0f172a",
        fg="#38bdf8",
    ).pack(pady=(2, 10))

    btn_frame = tk.Frame(root, bg="#0f172a")
    btn_frame.pack(pady=4)

    tk.Button(
        btn_frame,
        text="चालू करें (1 घंटा)",
        font=("Segoe UI", 11, "bold"),
        bg="#10b981",
        fg="#022c22",
        activebackground="#34d399",
        relief="flat",
        padx=18,
        pady=8,
        cursor="hand2",
        command=assistant.start_one_hour_session,
    ).pack(side="left", padx=8)

    tk.Button(
        btn_frame,
        text="बंद करें (Stop)",
        font=("Segoe UI", 11, "bold"),
        bg="#ef4444",
        fg="#ffffff",
        activebackground="#f87171",
        relief="flat",
        padx=20,
        pady=8,
        cursor="hand2",
        command=lambda: assistant.stop_session(speak_goodbye=True),
    ).pack(side="left", padx=8)

    input_frame = tk.Frame(root, bg="#0f172a")
    input_frame.pack(fill="x", padx=16, pady=(12, 6))

    cmd_entry = tk.Entry(
        input_frame,
        font=("Segoe UI", 10),
        bg="#1e293b",
        fg="#f8fafc",
        insertbackground="#f8fafc",
        relief="flat",
    )
    cmd_entry.pack(side="left", fill="x", expand=True, ipady=6, padx=(0, 8))

    def send_text_command(_event: object = None) -> None:
        text = sanitize_text(cmd_entry.get(), max_len=MAX_COMMAND_LENGTH)
        if not text:
            return
        cmd_entry.delete(0, tk.END)
        assistant.enqueue_command(text)

    cmd_entry.bind("<Return>", send_text_command)

    tk.Button(
        input_frame,
        text="Send",
        font=("Segoe UI", 10, "bold"),
        bg="#38bdf8",
        fg="#082f49",
        relief="flat",
        padx=14,
        pady=5,
        cursor="hand2",
        command=send_text_command,
    ).pack(side="left")

    log_box = scrolledtext.ScrolledText(
        root,
        height=10,
        font=("Consolas", 9),
        bg="#020617",
        fg="#e2e8f0",
        state="disabled",
        relief="flat",
    )
    log_box.pack(fill="both", expand=True, padx=16, pady=(4, 14))

    def refresh_timer() -> None:
        left = assistant.remaining_seconds()
        timer_var.set(format_countdown(left))
        if assistant.wake_up_mode and left > 0:
            if assistant.is_sleeping:
                status_var.set(f"Paused • {format_countdown(left)} baki")
                status_label.configure(fg="#fbbf24")
            else:
                status_var.set(f"ACTIVE • {format_countdown(left)} baki")
                status_label.configure(fg="#34d399")
        root.after(500, refresh_timer)

    def on_close() -> None:
        assistant.shutdown()
        root.destroy()

    root.protocol("WM_DELETE_WINDOW", on_close)
    root.after(200, assistant.start_one_hour_session)
    root.after(500, refresh_timer)
    root.mainloop()


def run_cli() -> None:
    assistant = NainaWakeAssistant()
    assistant.start_one_hour_session()
    print("Commands: 'start' = 1-Hr ON, 'stop' = Band Karo, 't' = Time left, 'q' = Quit")
    try:
        while assistant.running:
            try:
                cmd = input().strip()
            except EOFError:
                break
            low = cmd.lower()
            if low in ("start", "on"):
                assistant.start_one_hour_session()
            elif low in ("stop", "off", "band"):
                assistant.stop_session(speak_goodbye=True)
            elif low == "t":
                print(f"[Timer]: {format_countdown(assistant.remaining_seconds())} remaining")
            elif low in ("q", "quit", "exit"):
                break
            elif cmd:
                assistant.enqueue_command(cmd)
    except KeyboardInterrupt:
        pass
    finally:
        assistant.shutdown()


if __name__ == "__main__":
    force_cli = "--cli" in sys.argv
    if force_cli:
        run_cli()
    else:
        try:
            run_gui()
        except Exception as gui_err:
            print(f"[GUI unavailable ({gui_err}), switching to CLI mode]")
            run_cli()
