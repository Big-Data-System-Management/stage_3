import argparse
import csv
import re
import sys
from collections import defaultdict
from pathlib import Path

BENCHMARK_DIR = Path(__file__).resolve().parent
DEFAULT_OUT_DIR = BENCHMARK_DIR / "results" / "task-matrix"

LINE = re.compile(
    r"node=(?P<node>\S+) instance=(?P<instance>\S+) role=(?P<role>\S+) task=(?P<task>\S+) "
    r"book=(?P<book>\S+) result=(?P<result>\S+) ms=(?P<ms>\d+)"
)
RESULTS = ["ok", "skipped", "missing", "invalid", "error"]


def parse_args():
    parser = argparse.ArgumentParser(
        description="Count the tasks of each node from the task lines of the service logs and build the node x task matrix.")
    parser.add_argument("paths", nargs="+", type=Path, help="log files or folders with log files")
    parser.add_argument("--by-instance", action="store_true", help="group by instance instead of by node")
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR, help=f"folder for the CSV files (default {DEFAULT_OUT_DIR})")
    return parser.parse_args()


def log_files(paths):
    for path in paths:
        if path.is_dir():
            yield from sorted(file for file in path.rglob("*") if file.is_file())
        elif path.is_file():
            yield path
        else:
            sys.exit(f"Not a file or folder: {path}")


def read_tasks(paths):
    tasks = []
    for file in log_files(paths):
        with open(file, encoding="utf-8", errors="replace") as lines:
            for line in lines:
                match = LINE.search(line)
                if match:
                    tasks.append(match.groupdict())
    return tasks


def summarize(tasks, group):
    summary = defaultdict(lambda: {"results": defaultdict(int), "ms": 0})
    for task in tasks:
        entry = summary[(task[group], task["task"])]
        entry["results"][task["result"]] += 1
        entry["ms"] += int(task["ms"])
    return summary


def write_summary(summary, group, out_dir):
    path = out_dir / f"tasks_by_{group}.csv"
    with open(path, "w", newline="", encoding="utf-8") as output:
        writer = csv.writer(output)
        writer.writerow([group, "task", *RESULTS, "other", "total", "mean_ms"])
        for (key, task), entry in sorted(summary.items()):
            counts = entry["results"]
            total = sum(counts.values())
            other = total - sum(counts[result] for result in RESULTS)
            writer.writerow([key, task, *(counts[result] for result in RESULTS), other, total, f"{entry['ms'] / total:.1f}"])
    return path


def matrix(summary):
    rows = sorted({key for key, _ in summary})
    columns = sorted({task for _, task in summary})
    cells = {(key, task): entry["results"]["ok"] for (key, task), entry in summary.items()}
    return rows, columns, cells


def write_matrix(rows, columns, cells, group, out_dir):
    path = out_dir / f"matrix_by_{group}.csv"
    with open(path, "w", newline="", encoding="utf-8") as output:
        writer = csv.writer(output)
        writer.writerow([group, *columns])
        for row in rows:
            writer.writerow([row, *(cells.get((row, column), 0) for column in columns)])
    return path


def markdown(rows, columns, cells, group):
    lines = [f"| {group} | " + " | ".join(columns) + " |", "|---|" + "---:|" * len(columns)]
    for row in rows:
        lines.append(f"| {row} | " + " | ".join(str(cells.get((row, column), 0)) for column in columns) + " |")
    return "\n".join(lines)


def main():
    args = parse_args()
    group = "instance" if args.by_instance else "node"
    tasks = read_tasks(args.paths)
    if not tasks:
        sys.exit("No task lines found")
    summary = summarize(tasks, group)
    args.out_dir.mkdir(parents=True, exist_ok=True)
    rows, columns, cells = matrix(summary)
    summary_csv = write_summary(summary, group, args.out_dir)
    matrix_csv = write_matrix(rows, columns, cells, group, args.out_dir)
    print(f"{len(tasks)} task lines. Tasks with result ok per {group}:\n")
    print(markdown(rows, columns, cells, group))
    print(f"\nWrote {summary_csv} and {matrix_csv}")


if __name__ == "__main__":
    main()
