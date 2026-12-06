import argparse
import sys
from pathlib import Path

from plot import MUTED_INK, SECONDARY_INK, SERIES, line, save

import matplotlib.pyplot as plt
import pandas as pd

CRITICAL = "#dc3c3d"
GOOD = "#0aac23"
REQUEST_COLUMNS = {"sent_ms", "latency_us", "status"}
EVENT_STYLE = {"down": (CRITICAL, "--"), "up": (SECONDARY_INK, ":"), "healthy": (GOOD, "-.")}
CLOSED_LOOP_NOTE = "Errors per second are not drawn: in a closed loop, users that get fast errors send more requests."


def parse_args():
    parser = argparse.ArgumentParser(description="Draw the charts of the cluster benchmarks from the results folder of automation")
    parser.add_argument("results", type=Path, help="results folder of the coordinator, with one folder per run")
    parser.add_argument("--out", type=Path, help="folder for the charts and tables (default RESULTS/plots)")
    return parser.parse_args()


def short(container):
    return container.removeprefix("stage3-")


def count(number, noun):
    return f"{number} {noun}" + ("" if number == 1 else "s")


def footnote(figure, text):
    figure.text(0, -0.04, text, color=MUTED_INK, fontsize=8)


def request_files(folder, run_id):
    for path in sorted(folder.glob(f"{run_id}-*.csv")):
        if REQUEST_COLUMNS <= set(pd.read_csv(path, nrows=0).columns):
            yield path


def per_second(folder, run_id, window):
    files = list(request_files(folder, run_id))
    if not files:
        timeline = pd.read_csv(folder / "timeline.csv")
        start_ms = int(timeline.second.min()) * 1000
        seconds = pd.DataFrame({"second": timeline.second - timeline.second.min(), "ok": timeline.requests - timeline.errors,
                                "errors": timeline.errors, "p95_ms": timeline.p95_ms})
        return start_ms, seconds, None
    requests = pd.concat([pd.read_csv(path, usecols=["sent_ms", "latency_us", "status"]) for path in files], ignore_index=True)
    start_ms = int(requests.sent_ms.min())
    requests["second"] = (requests.sent_ms - start_ms) // 1000
    requests = requests[requests.second < window]
    requests["ok"] = requests.status == 200
    good = requests[requests.ok]
    seconds = pd.DataFrame({"second": range(window)}).set_index("second")
    seconds["ok"] = good.groupby("second").size()
    seconds["errors"] = requests[~requests.ok].groupby("second").size()
    seconds["p95_ms"] = good.groupby("second").latency_us.quantile(0.95) / 1000
    seconds = seconds.fillna({"ok": 0, "errors": 0}).reset_index()
    return start_ms, seconds, good.latency_us / 1000


def chaos_steps(folder, run_id, start_ms):
    steps = []
    for path in sorted(folder.glob(f"{run_id}-chaos-*.csv")):
        events = pd.read_csv(path)
        if events.empty:
            continue
        times = {}
        for event, rows in events.groupby("event"):
            moment = rows.epoch_ms.max() if event == "healthy" else rows.epoch_ms.min()
            times[event] = (moment - start_ms) / 1000
        steps.append({"run_id": run_id, "node": events.node.iloc[0], "containers": "+".join(short(c) for c in events.container.unique()),
                      "action": events.action.iloc[0], "down_s": times.get("down"), "up_s": times.get("up"),
                      "healthy_s": times.get("healthy")})
    return steps


def read_load_runs(root):
    runs, steps, timelines = [], [], {}
    for folder in sorted(path for path in root.iterdir() if path.is_dir()):
        configs = list(folder.glob("*-config.csv"))
        if not configs or not (folder / "summary.csv").exists():
            continue
        config = pd.read_csv(configs[0], keep_default_na=False).iloc[0]
        summary = pd.read_csv(folder / "summary.csv").iloc[0]
        run_id, window = config.run_id, int(summary.window_s)
        start_ms, seconds, latencies = per_second(folder, run_id, window)
        run_steps = chaos_steps(folder, run_id, start_ms)
        failing = seconds[seconds.errors > 0].second
        run = {"run_id": run_id, "design": config.design, "workers": int(config.workers), "clients": int(config.clients),
               "users": int(config.clients) * int(config.users_per_client), "duration_s": window, "chaos": config.chaos,
               "requests": int(summary.requests), "ok": int(seconds.ok.sum()), "ok_per_s": seconds.ok.sum() / window,
               "seconds_with_errors": int(len(failing)),
               "first_error_s": int(failing.min()) if len(failing) else None,
               "errors_end_s": int(failing.max()) + 1 if len(failing) else None}
        if latencies is not None and len(latencies):
            run["p50_ms"], run["p95_ms"] = latencies.quantile(0.5), latencies.quantile(0.95)
        else:
            run["p50_ms"], run["p95_ms"] = summary.p50_ms, summary.p95_ms
        for step in run_steps:
            step["errors_end_s"] = run["errors_end_s"]
            step["errors_after_up_s"] = None if step["up_s"] is None or run["errors_end_s"] is None else round(run["errors_end_s"] - step["up_s"], 1)
            step["healthy_after_up_s"] = None if step["up_s"] is None or step["healthy_s"] is None else round(step["healthy_s"] - step["up_s"], 1)
        runs.append(run)
        steps.extend(run_steps)
        timelines[run_id] = (seconds, run_steps, run)
    return pd.DataFrame(runs), pd.DataFrame(steps), timelines


def plot_chaos(run_id, seconds, steps, run, target):
    figure, (top, bottom) = plt.subplots(2, 1, figsize=(9, 5.5), sharex=True, gridspec_kw={"height_ratios": [2, 1]})
    for second in seconds[seconds.errors > 0].second:
        for axis in (top, bottom):
            axis.axvspan(second, second + 1, color=CRITICAL, alpha=0.12, linewidth=0)
    top.plot(seconds.second + 0.5, seconds.ok, color=SERIES[0], linewidth=2, label="Successful requests")
    bottom.plot(seconds.second + 0.5, seconds.p95_ms, color=SERIES[0], linewidth=2)
    top.fill_between([], [], color=CRITICAL, alpha=0.12, label="Second with errors")
    peak = seconds.ok.max()
    for step in steps:
        for event, (color, style) in EVENT_STYLE.items():
            moment = step[f"{event}_s"]
            if moment is None or pd.isna(moment):
                continue
            for axis in (top, bottom):
                axis.axvline(moment, color=color, linestyle=style, linewidth=1.2)
            top.text(moment, peak * 1.02, f" {step['containers']} {step['action'] if event == 'down' else event}",
                     rotation=90, va="bottom", ha="right", fontsize=8, color=SECONDARY_INK)
    top.set_title(f"{run_id}: {run['seconds_with_errors']} seconds with errors", pad=60)
    top.set_ylabel("Successful requests per second")
    top.set_ylim(0, peak * 1.02)
    top.legend(loc="lower right")
    bottom.set_ylabel("p95 of successful (ms)")
    bottom.set_xlabel("Seconds since the load started")
    bottom.set_ylim(bottom=0)
    bottom.set_xlim(0, len(seconds))
    footnote(figure, f"Design {run['design']}, {count(run['workers'], 'worker')}, {count(run['users'], 'user')} on "
                     f"{count(run['clients'], 'client')}, "
                     f"chaos {run['chaos']}. {CLOSED_LOOP_NOTE}")
    save(figure, target, f"chaos-{run_id}")


def label_ends(axis, labels, gap_px=14):
    axis.get_xlim(), axis.get_ylim()
    placed = []
    for x, y, text in sorted(labels, key=lambda item: item[1]):
        pixel = axis.transData.transform((x, y))[1]
        target = max(pixel, placed[-1] + gap_px) if placed else pixel
        placed.append(target)
        shift = (target - pixel) * 72 / axis.figure.dpi
        axis.annotate(text, (x, y), xytext=(6, shift), textcoords="offset points", va="center", fontsize=9, color=SECONDARY_INK)


def grouped(runs, keys):
    return runs.groupby(keys, as_index=False).agg(ok_per_s=("ok_per_s", "mean"), ok_spread=("ok_per_s", "std"),
                                                 p95_ms=("p95_ms", "mean"), p95_spread=("p95_ms", "std"),
                                                 repetitions=("run_id", "count")).fillna({"ok_spread": 0, "p95_spread": 0})


def plot_scaling(runs, target):
    clean = runs[runs.chaos == ""]
    configs = grouped(clean, ["design", "workers", "users"])
    best = configs.loc[configs.groupby(["design", "workers"]).ok_per_s.idxmax()] if len(configs) else configs
    designs = [design for design, group in best.groupby("design") if group.workers.nunique() >= 2]
    if not designs:
        print("[plot] Scaling skipped: no design has runs with two or more worker counts")
        return
    figure, axes = plt.subplots(1, 2, figsize=(12, 4), gridspec_kw={"wspace": 0.35})
    ends = ([], [])
    for color, design in zip(SERIES, designs):
        group = best[best.design == design].sort_values("workers")
        line(axes[0], group.workers, group.ok_per_s, group.ok_spread, color, design)
        line(axes[1], group.workers, group.p95_ms, group.p95_spread, color, design)
        ends[0].append((group.workers.iloc[-1], group.ok_per_s.iloc[-1], design))
        ends[1].append((group.workers.iloc[-1], group.p95_ms.iloc[-1], design))
    axes[0].set_title("Highest successful throughput")
    axes[0].set_ylabel("Successful requests per second")
    axes[1].set_title("p95 of successful requests at that load")
    axes[1].set_ylabel("Milliseconds")
    for axis in axes:
        axis.set_xlabel("Workers")
        axis.set_xticks(sorted(best.workers.unique()))
        axis.set_ylim(bottom=0)
    for axis, labels in zip(axes, ends):
        label_ends(axis, labels)
    axes[0].legend(loc="best")
    footnote(figure, "For each design and worker count, the user level with the highest successful throughput. Runs without chaos; mean of the repetitions.")
    save(figure, target, "scaling")


def plot_saturation(runs, target):
    configs = grouped(runs[runs.chaos == ""], ["design", "workers", "users"])
    for design, data in configs.groupby("design"):
        counts = [workers for workers, group in data.groupby("workers") if group.users.nunique() >= 2]
        if not counts:
            continue
        if len(counts) > len(SERIES):
            print(f"[plot] Saturation of {design}: only the first {len(SERIES)} worker counts are drawn")
            counts = counts[:len(SERIES)]
        figure, axes = plt.subplots(1, 2, figsize=(12, 4), gridspec_kw={"wspace": 0.35})
        ends = ([], [])
        for color, workers in zip(SERIES, counts):
            group = data[data.workers == workers].sort_values("users")
            name = count(workers, "worker")
            line(axes[0], group.users, group.ok_per_s, group.ok_spread, color, name)
            line(axes[1], group.users, group.p95_ms, group.p95_spread, color, name)
            ends[0].append((group.users.iloc[-1], group.ok_per_s.iloc[-1], name))
            ends[1].append((group.users.iloc[-1], group.p95_ms.iloc[-1], name))
        axes[0].set_title(f"{design}: successful throughput")
        axes[0].set_ylabel("Successful requests per second")
        axes[1].set_title(f"{design}: p95 of successful requests")
        axes[1].set_ylabel("Milliseconds")
        for axis in axes:
            axis.set_xlabel("Simultaneous users")
            axis.set_xticks(sorted(data.users.unique()))
            axis.set_ylim(bottom=0)
        for axis, labels in zip(axes, ends):
            label_ends(axis, labels)
        axes[0].legend(loc="best")
        footnote(figure, "Closed loop: each user sends the next request when the previous one answers. Runs without chaos; mean of the repetitions.")
        save(figure, target, f"saturation-{design}")


def read_books_runs(root):
    runs, timelines = [], {}
    for path in sorted(root.glob("*/*-books-summary.csv")):
        summary = pd.read_csv(path, keep_default_na=False)
        run_id = summary.run_id.iloc[0]
        requested_at = int(summary.requested_at.iloc[0])
        complete = (summary.complete_at != "").all()
        slowest = summary.seconds.max()
        runs.append({"run_id": run_id, "design": summary.design.iloc[0], "workers": int(summary.workers.iloc[0]),
                     "requested": int(summary.requested.iloc[0]), "complete": complete, "seconds_all": slowest,
                     "books_per_s": summary.requested.iloc[0] / slowest if complete else None,
                     "datalake_s": summary[summary.instance == "datalake"].seconds.max()})
        timeline_path = path.with_name(f"{run_id}-books.csv")
        if timeline_path.exists():
            timeline = pd.read_csv(timeline_path)
            timeline["t"] = (timeline.epoch_ms - requested_at) / 1000
            timelines[run_id] = (timeline, runs[-1])
    return pd.DataFrame(runs), timelines


def plot_books_timeline(run_id, timeline, run, target):
    figure, axis = plt.subplots(figsize=(8, 4))
    workers = [name for name in timeline.instance.unique() if name != "datalake"]
    data = timeline[timeline.instance == "datalake"]
    if len(data):
        axis.step(data.t, data.books, where="post", color=SECONDARY_INK, linestyle="--", linewidth=2, label="Datalake")
    for index, name in enumerate(workers):
        color = SERIES[index] if len(workers) <= len(SERIES) else SERIES[0]
        data = timeline[timeline.instance == name]
        axis.step(data.t, data.books, where="post", color=color, linewidth=2, label=f"Index of {name}")
    axis.axhline(run["requested"], color=MUTED_INK, linewidth=1)
    axis.set_title(f"{run_id}: {run['requested']} books requested")
    axis.set_xlabel("Seconds since the request")
    axis.set_ylabel("Books")
    axis.set_ylim(0, run["requested"] * 1.05)
    axis.set_xlim(left=0)
    axis.legend(loc="lower right")
    footnote(figure, f"Design {run['design']}, {count(run['workers'], 'worker')}. Each worker line is the number of books its search instance reports on /ready.")
    save(figure, target, f"books-{run_id}")


def plot_books_scaling(runs, target):
    done = runs[runs.complete]
    data = done.groupby(["design", "workers"], as_index=False).agg(books_per_s=("books_per_s", "mean"),
                                                                    spread=("books_per_s", "std")).fillna({"spread": 0})
    designs = [design for design, group in data.groupby("design") if group.workers.nunique() >= 2]
    if not designs:
        print("[plot] Books scaling skipped: no design has complete runs with two or more worker counts")
        return
    figure, axis = plt.subplots(figsize=(7, 4))
    ends = []
    for color, design in zip(SERIES, designs):
        group = data[data.design == design].sort_values("workers")
        line(axis, group.workers, group.books_per_s, group.spread, color, design)
        ends.append((group.workers.iloc[-1], group.books_per_s.iloc[-1], design))
    axis.set_title("Books per second until every worker has indexed them")
    axis.set_xlabel("Workers")
    axis.set_ylabel("Books per second")
    axis.set_xticks(sorted(data.workers.unique()))
    axis.set_ylim(bottom=0)
    label_ends(axis, ends)
    axis.legend(loc="best")
    footnote(figure, "Books requested divided by the time until the slowest instance has them all; mean of the repetitions.")
    save(figure, target, "books-scaling")


def write(table, target, name):
    if table.empty:
        return
    path = target / name
    table.to_csv(path, index=False, float_format="%.2f")
    print(f"[table] {path}")


def main():
    args = parse_args()
    if not args.results.is_dir():
        sys.exit(f"Not a folder: {args.results}")
    target = args.out or args.results / "plots"
    target.mkdir(parents=True, exist_ok=True)
    load_runs, steps, timelines = read_load_runs(args.results)
    books_runs, books_timelines = read_books_runs(args.results)
    if load_runs.empty and books_runs.empty:
        sys.exit(f"No load or books runs in {args.results}")
    write(load_runs, target, "load-runs.csv")
    write(steps, target, "chaos-steps.csv")
    write(books_runs, target, "books-runs.csv")
    for run_id, (seconds, run_steps, run) in timelines.items():
        if run["chaos"]:
            plot_chaos(run_id, seconds, run_steps, run, target)
    if not load_runs.empty:
        plot_scaling(load_runs, target)
        plot_saturation(load_runs, target)
    for run_id, (timeline, run) in books_timelines.items():
        plot_books_timeline(run_id, timeline, run, target)
    if not books_runs.empty:
        plot_books_scaling(books_runs, target)


if __name__ == "__main__":
    main()
