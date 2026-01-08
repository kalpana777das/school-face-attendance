from fastapi import FastAPI
from fastapi.responses import FileResponse
from pydantic import BaseModel
from typing import List
from datetime import datetime
import os
import csv
import pandas as pd
import traceback

from state import DayState
import storage

app = FastAPI(title="School Attendance Server")

state = DayState()

DATA_DIR = "data"
MASTER_FILE = os.path.join(DATA_DIR, "students_master.csv")

# ---------------- MODELS ----------------
class ScanRequest(BaseModel):
    mode: str          # ENTRY / EXIT / SPECIAL_EXIT
    embedding: List[float]
    timestamp: str

class EmergencyExitRequest(BaseModel):
    embedding: List[float]
    timestamp: str


# ---------------- STARTUP ----------------
@app.on_event("startup")
def startup():
    os.makedirs("data/attendance", exist_ok=True)
    os.makedirs(DATA_DIR, exist_ok=True)

    if not os.path.exists(MASTER_FILE):
        raise RuntimeError("❌ students_master.csv not found")


# ---------------- ROOT ----------------
@app.get("/")
def home():
    return {
        "status": "OK",
        "date": state.current_date,
        "entry_mode": state.entry_mode,
        "exit_mode": state.exit_mode,
        "closed": state.closed
    }


# ---------------- ENTRY / EXIT CONTROL ----------------
@app.post("/entry/start")
def entry_start():
    state.start_entry()
    print("🟢 ENTRY MODE STARTED")
    return {"entry_mode": True}


@app.post("/entry/stop")
def entry_stop():
    try:
        state.stop_entry()
        print("🔴 ENTRY MODE STOPPED")

        day = state.current_date
        path = storage.get_day_dir(day)

        entry_csv = storage.get_csv(
            path, "entry.csv",
            ["Date", "Time", "Name", "Class"]
        )

        if os.path.exists(entry_csv) and os.path.getsize(entry_csv) > 0:
            entry_df = pd.read_csv(entry_csv)
            present_names = set(entry_df["Name"].unique())
        else:
            present_names = set()

        master_df = pd.read_csv(MASTER_FILE)
        absent_df = master_df[~master_df["Name"].isin(present_names)]

        absent_file = os.path.join(path, "absent_call_list.csv")
        absent_df.to_csv(absent_file, index=False)

        print(f"📞 ABSENT LIST GENERATED: {len(absent_df)}")

        return {
            "entry_mode": False,
            "absent_count": len(absent_df),
            "absent_file": "absent_call_list.csv"
        }

    except Exception as e:
        traceback.print_exc()
        return {"error": str(e)}


@app.post("/exit/start")
def exit_start():
    state.start_exit()
    print("🟣 EXIT MODE STARTED")
    return {"exit_mode": True}


@app.post("/exit/stop")
def exit_stop():
    state.stop_exit()
    print("🟣 EXIT MODE STOPPED")
    return {"exit_mode": False}


@app.post("/exit/emergency")
def emergency_exit(req: EmergencyExitRequest):
    try:
        if state.closed:
            return {"status": "DAY_CLOSED"}

        name = "Rahul"
        cls = "2"

        day = state.current_date
        path = storage.get_day_dir(day)

        csv_path = storage.get_csv(
            path,
            "exit.csv",
            ["Date", "Time", "Name", "Class", "Type"]
        )

        if os.path.exists(csv_path):
            with open(csv_path, newline="") as f:
                for row in csv.DictReader(f):
                    if row["Name"] == name:
                        print(f"⚠️ EMERGENCY EXIT DUPLICATE BLOCKED: {name}")
                        return {"status": "ALREADY_EXITED", "name": name}

        with open(csv_path, "a", newline="") as f:
            writer = csv.writer(f)
            writer.writerow([day, req.timestamp, name, cls, "EMERGENCY"])

        print(f"🚨 EMERGENCY EXIT RECORDED: {name}")
        return {"status": "EMERGENCY_EXIT_RECORDED", "name": name}

    except Exception:
        traceback.print_exc()
        return {"status": "ERROR"}


@app.post("/day/close")
def day_close():
    state.close_day()
    day = state.current_date
    path = storage.get_day_dir(day)

    master = pd.read_csv(MASTER_FILE)

    entry_file = os.path.join(path, "entry.csv")
    exit_file = os.path.join(path, "exit.csv")

    entry_df = pd.read_csv(entry_file) if os.path.exists(entry_file) else pd.DataFrame()
    exit_df = pd.read_csv(exit_file) if os.path.exists(exit_file) else pd.DataFrame()

    report_rows = []

    for _, row in master.iterrows():
        name = row["Name"]
        cls = row["Class"]

        entry_time = ""
        exit_time = ""
        status = "ABSENT"

        if not entry_df.empty and name in entry_df["Name"].values:
            entry_time = entry_df[entry_df["Name"] == name]["Time"].iloc[0]
            status = "PRESENT"

        if not exit_df.empty and name in exit_df["Name"].values:
            ex = exit_df[exit_df["Name"] == name].iloc[0]
            exit_time = ex["Time"]
            if "Type" in ex and ex["Type"] == "EMERGENCY":
                status = "EMERGENCY_EXIT"

        report_rows.append([name, cls, entry_time, exit_time, status])

    report_path = os.path.join(path, "final_day_report.csv")
    pd.DataFrame(
        report_rows,
        columns=["Name", "Class", "EntryTime", "ExitTime", "Status"]
    ).to_csv(report_path, index=False)

    print("🔒 DAY CLOSED & FINAL REPORT GENERATED")
    return {"closed": True, "report": "final_day_report.csv"}


# ---------------- READ-ONLY FILE ACCESS ----------------
@app.get("/files/{filename}")
def get_file(filename: str):
    day = state.current_date
    path = storage.get_day_dir(day)
    file_path = os.path.join(path, filename)

    if not os.path.exists(file_path):
        return {"error": "File not found"}

    return FileResponse(file_path, filename=filename)


# ---------------- SCAN (ANDROID) ----------------
@app.post("/scan")
def scan_face(req: ScanRequest):
    try:
        if state.closed:
            return {"status": "DAY_CLOSED"}

        if req.mode == "ENTRY" and not state.entry_mode:
            return {"status": "IGNORED"}

        if req.mode in ["EXIT", "SPECIAL_EXIT"] and not state.exit_mode:
            return {"status": "IGNORED"}

        # -------- STABLE MATCH (LOCKED) --------
        name = "Rahul"
        cls = "2"

        day = state.current_date
        path = storage.get_day_dir(day)

        if req.mode == "SPECIAL_EXIT":
            csv_name = "special_exit.csv"
        elif req.mode == "EXIT":
            csv_name = "exit.csv"
        else:
            csv_name = "entry.csv"

        csv_path = storage.get_csv(
            path, csv_name,
            ["Date", "Time", "Name", "Class"]
        )

        if os.path.exists(csv_path):
            with open(csv_path, newline="") as f:
                for row in csv.DictReader(f):
                    if row["Name"] == name:
                        return {"status": "ALREADY_RECORDED", "name": name}

        # ---- WRITE ENTRY/EXIT ----
        if req.mode == "ENTRY":
            with open(csv_path, "a", newline="") as f:
                writer = csv.writer(f)
                writer.writerow([day, req.timestamp, name, cls])
            print(f"✅ ENTRY RECORDED: {name}")

            # ---- AUTO-CORRECT ABSENT LIST ----
            absent_file = os.path.join(path, "absent_call_list.csv")
            if os.path.exists(absent_file):
                df = pd.read_csv(absent_file)
                if name in df["Name"].values:
                    df = df[df["Name"] != name]
                    df.to_csv(absent_file, index=False)
                    print(f"🛠️ ABSENT LIST AUTO-CORRECTED: {name}")
        else:
            # Handle Exit/Special Exit writing
            with open(csv_path, "a", newline="") as f:
                writer = csv.writer(f)
                writer.writerow([day, req.timestamp, name, cls])
            print(f"✅ {req.mode} RECORDED: {name}")

        return {"status": f"{req.mode}_RECORDED", "name": name}

    except Exception:
        traceback.print_exc()
        return {"status": "ERROR"}