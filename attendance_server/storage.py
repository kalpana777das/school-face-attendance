import os
import pandas as pd

BASE_DIR = "data/attendance"

def get_day_dir(day):
    path = os.path.join(BASE_DIR, day)
    os.makedirs(path, exist_ok=True)
    return path

def get_csv(path, filename, columns):
    file_path = os.path.join(path, filename)

    if not os.path.exists(file_path):
        df = pd.DataFrame(columns=columns)
        df.to_csv(file_path, index=False)

    return file_path

def append_unique(csv_path, row, key):
    df = pd.read_csv(csv_path)

    if key in df.columns and row[key] in df[key].values:
        return False

    df.loc[len(df)] = row
    df.to_csv(csv_path, index=False)
    return True

def append_exit(csv_path, row):
    df = pd.read_csv(csv_path)

    if "Name" in df.columns:
        df = df[df["Name"] != row["Name"]]

    df.loc[len(df)] = row
    df.to_csv(csv_path, index=False)

def write_absent(all_students, present_names, day):
    path = get_day_dir(day)

    rows = []
    for s in all_students:
        if s["Name"] not in present_names:
            rows.append({
                "Name": s["Name"],
                "Class": s["Class"],
                "Parent": s["Parent"],
                "Phone": s["Phone"]
            })

    df = pd.DataFrame(
        rows,
        columns=["Name", "Class", "Parent", "Phone"]
    )

    df.to_csv(os.path.join(path, "absent.csv"), index=False)
