#!/usr/bin/env python3
"""The compile list: what Android compiles of OwnTV while it installs the app.

  compile_list.py record FOLDER APP      runs BaselineProfileGenerator on the connected device and puts the recordings of
                                         APP (the id of the copy that is recorded) in FOLDER. ANDROID_SERIAL picks the device
  compile_list.py make FOLDER            writes the list in app/src/main/generated/baselineProfiles from those recordings
  compile_list.py show LIST...           counts what is in a list
  compile_list.py files BUILD APK...     puts the list a build made beside each APK, as <apk>.android9.dm and
                                         <apk>.android12.dm, after checking that Android can read it.
                                         BUILD is the folder with that APK, such as app/build/outputs/apk/standard/release

Why a recording is not shipped as it is: a line can have the flags H (hot), S (ran in the start) and P (ran later). With
"speed-profile" Android 9 to 14 compile the lines with H and nothing else; the rest runs interpreted until it has been
used a lot. A recording of a few minutes gives almost no line of OwnTV itself an H. So every method that ran gets one.
"""
import argparse, collections, re, shutil, subprocess, sys, zipfile
from pathlib import Path

LISTS = Path(__file__).resolve().parents[2] / "app/src/main/generated/baselineProfiles"
GENERATOR = "tv.own.owntv.baselineprofile"
LINE = re.compile(r"^([HSP]*)(L[^;\s]+;)(->\S+)?$")

# A recording that does not have these pages was made with an app that was not set up, or a walk that got stuck. Each name is
# a file that only runs when that page is drawn, so no view model: some of those already work while the app starts.
PAGES = {
    "Home": "features/home/HomeScreen",
    "Live TV": "features/live/LiveScreen",
    "the guide": "features/epg/GuideGrid",
    "a day of the guide": "features/epg/ProgrammeDayPage",
    "Watch back": "features/watchback/WatchbackPage",
    "films": "features/movies/MoviesScreen",
    "the page of a film": "features/shell/components/MediaDetailsScreen",
    "series": "features/series/SeriesScreen",
    "the page of a series": "features/series/SeriesPage",
    "search": "features/search/SearchRows",
    "sports": "features/sports/SportsHubScreen",
    "the library": "features/more/LibraryScreen",
    "My files": "features/files/FilesScreen",
    "settings": "features/shell/components/SettingsScreen",
    "the controls of the player": "player/PlayerHudButtons",
    "the channel list over the player": "features/shell/components/ChannelListOverlay",
    "Multiview": "features/multiview/MultiviewScreen",
}

# How the two formats begin: Android 9 to 11, and Android 12 and newer.
FORMATS = {"android9": b"pro\x00010\x00", "android12": b"pro\x00015\x00"}


def die(why):
    sys.exit(f"compile_list.py: {why}")


def read(path):
    """The lines of a list as {class or method: flags}. Lines for arrays and inline caches are left out: Android 9 refuses them."""
    found = {}
    for number, line in enumerate(Path(path).read_text().splitlines(), 1):
        line = line.strip()
        if not line or line.startswith(("#", "[")) or "+" in line.split("->")[0]:
            continue
        m = LINE.match(line)
        if not m:
            die(f"{path}:{number} is not a line of a compile list: {line[:120]}")
        flags, name = m[1], m[2] + (m[3] or "")
        found[name] = found.get(name, set()) | set(flags)
    return found


def write(path, rules):
    lines = ("".join(f for f in "HSP" if f in flags) + name for name, flags in sorted(rules.items()))
    path.write_text("\n".join(lines) + "\n")


def hot(rules):
    """A class has no flags: it is loaded ahead, not compiled."""
    return {name: flags | {"H"} if "->" in name else set() for name, flags in rules.items()}


def count(rules):
    methods = [name for name in rules if "->" in name]
    own = [name for name in methods if name.startswith("Ltv/own/")]
    is_hot = lambda names: sum("H" in rules[name] for name in names)
    return f"{len(rules) - len(methods)} classes, {len(methods)} methods ({is_hot(methods)} compiled), of OwnTV {len(own)} ({is_hot(own)} compiled)"


def missing_pages(start, everything):
    """The pages the walk never drew. What already ran in the start is no proof of that, except for Home."""
    def drawn(page, name):
        rules = everything if page == "Home" else everything.keys() - start.keys()
        return any(rule.startswith("Ltv/own/owntv/" + name) and "->" in rule for rule in rules)
    return [page for page, name in PAGES.items() if not drawn(page, name)]


def record(args):
    folder = Path(args.folder)
    folder.mkdir(parents=True, exist_ok=True)
    # Else `make` could take a recording of an earlier time for the one that failed.
    for old in folder.glob("BaselineProfileGenerator_*-prof.txt"):
        old.unlink()
    subprocess.run(["adb", "logcat", "-c"], check=True)
    run = ["adb", "shell", "am", "instrument", "-w", "-e", "targetAppId", args.app, f"{GENERATOR}/androidx.test.runner.AndroidJUnitRunner"]
    out = subprocess.run(run, capture_output=True, text=True).stdout
    log = subprocess.run(["adb", "logcat", "-d", "-s", "BaselineProfile"], capture_output=True, text=True).stdout
    print("\n".join(line for line in log.splitlines() if "BaselineProfile" in line))
    if "OK (2 tests)" not in out:
        die("the recording failed:\n" + out)
    for name in ("start-startup-prof.txt", "firstMinute-baseline-prof.txt"):
        name = "BaselineProfileGenerator_" + name
        subprocess.run(["adb", "pull", f"/storage/emulated/0/Android/media/{GENERATOR}/{name}", str(folder / name)], check=True)
    skipped = [line.split("not on the screen: ", 1)[1] for line in log.splitlines() if "not on the screen: " in line]
    if skipped:
        die("the walk went on without these, so the recording is not complete:\n  " + "\n  ".join(skipped))


def make(args):
    start, everything = {}, {}
    recorded = sorted(Path(args.folder).glob("BaselineProfileGenerator_*-prof.txt"))
    for path in recorded:
        rules = read(path)
        print(f"{path}: {count(rules)}")
        for target in [everything] + ([start] if "startup-prof" in path.name else []):
            for name, flags in rules.items():
                target[name] = target.get(name, set()) | flags
    if not start:
        die(f"no recording of the start in {args.folder}")
    missing = missing_pages(start, everything)
    if missing:
        die("the recording has nothing of: " + ", ".join(missing))
    LISTS.mkdir(parents=True, exist_ok=True)
    write(LISTS / "startup-prof.txt", hot(start))
    write(LISTS / "baseline-prof.txt", hot(everything))
    show(argparse.Namespace(lists=[LISTS / "startup-prof.txt", LISTS / "baseline-prof.txt"]))


def show(args):
    for path in args.lists:
        rules = read(path)
        print(f"{path}: {count(rules)}")
        if args.lists[-1] == path:
            parts = collections.Counter("/".join(name[1:].split("/")[:2]) for name, flags in rules.items() if "H" in flags)
            print("  compiled: " + ", ".join(f"{part} {n}" for part, n in parts.most_common(12)))


def files(args):
    built = {}
    for path in sorted(Path(args.build).glob("baselineProfiles/*/*.dm")):
        with zipfile.ZipFile(path) as dm:
            head = dm.read("primary.prof")[:8]
        for name, magic in FORMATS.items():
            if head == magic:
                built[name] = path
    missing = [name for name in FORMATS if name not in built]
    if missing:
        die(f"no list in the format of {' and '.join(missing)} in {args.build}/baselineProfiles")
    for apk in map(Path, args.apks):
        if apk.suffix != ".apk" or not apk.is_file():
            die(f"{apk} is not an APK")
        for name, path in built.items():
            target = apk.with_suffix(f".{name}.dm")
            shutil.copyfile(path, target)
            print(target)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(required=True, metavar="record | make | show | files")
    one = commands.add_parser("record"); one.add_argument("folder"); one.add_argument("app"); one.set_defaults(run=record)
    one = commands.add_parser("make"); one.add_argument("folder"); one.set_defaults(run=make)
    one = commands.add_parser("show"); one.add_argument("lists", nargs="+"); one.set_defaults(run=show)
    one = commands.add_parser("files"); one.add_argument("build"); one.add_argument("apks", nargs="+"); one.set_defaults(run=files)
    args = parser.parse_args()
    args.run(args)


if __name__ == "__main__":
    main()
