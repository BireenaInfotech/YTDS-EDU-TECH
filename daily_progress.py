"""Your Daily Progress: questions answered, accuracy and day streak.

Run:      python daily_progress.py        (opens the progress card)
Use in code:
    from daily_progress import DailyProgress
    progress = DailyProgress()
    progress.record_answer(is_correct=True)
    print(progress.summary())

Uses only the Python standard library.
"""
import json
from datetime import date, timedelta
from pathlib import Path

DATA_FILE = Path(__file__).with_name("daily_progress.json")


class DailyProgress:
    def __init__(self, data_file=DATA_FILE):
        self.data_file = Path(data_file)
        self.data = {"last_date": None, "questions": 0, "correct": 0, "streak": 0}
        if self.data_file.exists():
            try:
                saved = json.loads(self.data_file.read_text(encoding="utf-8"))
                self.data.update(saved)
            except (ValueError, TypeError):
                # Keep the damaged file for inspection and start fresh.
                self.data_file.replace(self.data_file.with_suffix(".bak"))

    def record_answer(self, is_correct, today=None):
        """Call once each time the student answers a question."""
        today = today or date.today()
        last = self.data["last_date"]
        if last != today.isoformat():
            yesterday = (today - timedelta(days=1)).isoformat()
            self.data["streak"] = self.data["streak"] + 1 if last == yesterday else 1
            self.data["questions"] = 0
            self.data["correct"] = 0
            self.data["last_date"] = today.isoformat()
        self.data["questions"] += 1
        self.data["correct"] += 1 if is_correct else 0
        self.data_file.write_text(json.dumps(self.data, indent=2), encoding="utf-8")

    def summary(self, today=None):
        """Return today's numbers. A new day starts at zero."""
        today = today or date.today()
        last = self.data["last_date"]
        active_today = last == today.isoformat()
        streak_alive = active_today or last == (today - timedelta(days=1)).isoformat()
        questions = self.data["questions"] if active_today else 0
        correct = self.data["correct"] if active_today else 0
        return {
            "questions": questions,
            "accuracy": round(correct * 100 / questions) if questions else 0,
            "streak": self.data["streak"] if streak_alive else 0,
        }


def show_card(progress):
    """Draw the 'Your Daily Progress' card in a desktop window."""
    import tkinter as tk

    background, tile, border = "#241868", "#223f86", "#3a56a0"
    window = tk.Tk()
    window.title("Your Daily Progress")
    window.configure(bg=background, padx=20, pady=16)

    tk.Label(window, text="Your Daily Progress", bg=background, fg="white",
             font=("Segoe UI", 16, "bold")).grid(row=0, column=0, columnspan=3,
                                                sticky="w", pady=(0, 10))

    stats = progress.summary()
    tiles = [
        (str(stats["questions"]), "Questions"),
        (f"{stats['accuracy']}%", "Accuracy"),
        (f"\U0001F525 {stats['streak']}", "Day Streak"),
    ]
    for column, (value, label) in enumerate(tiles):
        box = tk.Frame(window, bg=tile, width=120, height=95,
                       highlightthickness=1, highlightbackground=border)
        box.grid(row=1, column=column, padx=(0 if column == 0 else 12, 0))
        box.pack_propagate(False)
        tk.Label(box, text=value, bg=tile, fg="white",
                 font=("Segoe UI", 18, "bold")).pack(pady=(16, 2))
        tk.Label(box, text=label, bg=tile, fg="#b8ceff",
                 font=("Segoe UI", 10, "bold")).pack()

    window.resizable(False, False)
    window.mainloop()


if __name__ == "__main__":
    show_card(DailyProgress())
