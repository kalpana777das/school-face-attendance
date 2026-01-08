from datetime import date

class DayState:
    def __init__(self):
        self.current_date = date.today().isoformat()
        self.entry_mode = False
        self.exit_mode = False
        self.closed = False

    def new_day_if_needed(self):
        today = date.today().isoformat()
        if today != self.current_date:
            self.current_date = today
            self.entry_mode = False
            self.exit_mode = False
            self.closed = False

    def start_entry(self):
        if not self.closed:
            self.entry_mode = True
            self.exit_mode = False

    def stop_entry(self):
        self.entry_mode = False

    def start_exit(self):
        if not self.closed:
            self.exit_mode = True
            self.entry_mode = False

    def stop_exit(self):
        self.exit_mode = False

    def close_day(self):
        self.entry_mode = False
        self.exit_mode = False
        self.closed = True
