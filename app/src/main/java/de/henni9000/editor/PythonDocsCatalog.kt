package de.henni9000.editor

enum class DocCategory(val label: String) {
    ALL("All"),
    BUILTINS("Builtins"),
    STDLIB("Stdlib"),
    ANDROID_GUI("Android & GUI"),
    SNIPPETS("Snippets")
}

data class PythonDocItem(
    val id: String,
    val title: String,
    val category: DocCategory,
    val moduleTag: String,
    val signature: String,
    val summary: String,
    val snippetCode: String,
    val tags: List<String> = emptyList()
)

object PythonDocsCatalog {

    val items: List<PythonDocItem> = listOf(
        // Builtins
        PythonDocItem(
            id = "builtin_print",
            title = "print",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "print(*objects, sep=' ', end='\\n', flush=False)",
            summary = "Print objects to standard output separated by sep and terminated by end.",
            snippetCode = "print(\"Result:\", value, sep=\" \")",
            tags = listOf("output", "console", "stdout")
        ),
        PythonDocItem(
            id = "builtin_len",
            title = "len",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "len(s) -> int",
            summary = "Return the number of items in a sequence, string, or collection.",
            snippetCode = "count = len(items)",
            tags = listOf("size", "length", "sequence")
        ),
        PythonDocItem(
            id = "builtin_range",
            title = "range",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "range(start, stop[, step]) -> range",
            summary = "Generate an immutable integer progression from start (inclusive) to stop (exclusive).",
            snippetCode = "for i in range(0, 10, 2):\n    print(i)",
            tags = listOf("loop", "numbers", "iteration")
        ),
        PythonDocItem(
            id = "builtin_enumerate",
            title = "enumerate",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "enumerate(iterable, start=0) -> iterator",
            summary = "Yield (index, element) tuples while iterating over any sequence.",
            snippetCode = "for idx, item in enumerate(items, start=1):\n    print(f\"{idx}. {item}\")",
            tags = listOf("index", "loop", "tuple")
        ),
        PythonDocItem(
            id = "builtin_zip",
            title = "zip",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "zip(*iterables, strict=False) -> iterator",
            summary = "Aggregate elements from multiple iterables in parallel tuples.",
            snippetCode = "for name, score in zip(names, scores):\n    print(name, score)",
            tags = listOf("pair", "merge", "iterables")
        ),
        PythonDocItem(
            id = "builtin_sorted",
            title = "sorted",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "sorted(iterable, *, key=None, reverse=False) -> list",
            summary = "Return a new sorted list without mutating the original iterable.",
            snippetCode = "ranked = sorted(records, key=lambda r: r[\"score\"], reverse=True)",
            tags = listOf("sort", "order", "lambda")
        ),
        PythonDocItem(
            id = "builtin_map_filter",
            title = "map & filter",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "map(fn, iter) / filter(fn, iter) -> iterator",
            summary = "Transform or select elements lazily with functional predicates.",
            snippetCode = "evens = list(filter(lambda n: n % 2 == 0, nums))\nsquared = list(map(lambda n: n * n, evens))",
            tags = listOf("functional", "transform", "lambda")
        ),
        PythonDocItem(
            id = "builtin_sum_any_all",
            title = "sum, any, all",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "sum(iter, start=0) / any(iter) / all(iter)",
            summary = "Aggregate totals or short-circuit boolean checks across an iterable.",
            snippetCode = "total = sum(x for x in values if x > 0)\nhas_large = any(x >= 100 for x in values)\nall_valid = all(x is not None for x in values)",
            tags = listOf("aggregate", "boolean", "math")
        ),
        PythonDocItem(
            id = "builtin_open",
            title = "open",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "open(file, mode='r', encoding=None) -> file",
            summary = "Read or write files inside the workspace using a context manager.",
            snippetCode = "with open(\"data.txt\", \"w\", encoding=\"utf-8\") as f:\n    f.write(\"Hello PySlate\\n\")",
            tags = listOf("file", "io", "read", "write")
        ),
        PythonDocItem(
            id = "builtin_isinstance",
            title = "isinstance",
            category = DocCategory.BUILTINS,
            moduleTag = "builtin",
            signature = "isinstance(obj, class_or_tuple) -> bool",
            summary = "Check whether an object is an instance of a type or tuple of types.",
            snippetCode = "if isinstance(payload, (dict, list)):\n    print(\"Structured data:\", len(payload))",
            tags = listOf("type", "check", "guard")
        ),

        // Stdlib
        PythonDocItem(
            id = "stdlib_json",
            title = "json.loads / dumps",
            category = DocCategory.STDLIB,
            moduleTag = "json",
            signature = "json.loads(s) / json.dumps(obj, indent=2)",
            summary = "Parse JSON strings into Python dicts/lists and format dicts back to JSON.",
            snippetCode = "import json\n\npayload = {\"app\": \"PySlate\", \"version\": 3}\nraw = json.dumps(payload, indent=2)\nparsed = json.loads(raw)",
            tags = listOf("serialize", "api", "dict")
        ),
        PythonDocItem(
            id = "stdlib_math",
            title = "math",
            category = DocCategory.STDLIB,
            moduleTag = "math",
            signature = "math.sqrt / sin / cos / pi / ceil / floor",
            summary = "Standard floating-point math functions and constants.",
            snippetCode = "import math\n\nhyp = math.hypot(3, 4)\nangle = math.radians(45)\nprint(round(math.sin(angle), 4), hyp)",
            tags = listOf("trigonometry", "sqrt", "pi")
        ),
        PythonDocItem(
            id = "stdlib_re",
            title = "re (Regular Expressions)",
            category = DocCategory.STDLIB,
            moduleTag = "re",
            signature = "re.findall / search / sub / match",
            summary = "Match, extract, and replace text using regular expression patterns.",
            snippetCode = "import re\n\ntokens = re.findall(r\"[a-zA-Z_]+\\d+\", \"id12 item_45 end\")\nclean = re.sub(r\"\\s+\", \" \", \"hello   world\")",
            tags = listOf("regex", "pattern", "string")
        ),
        PythonDocItem(
            id = "stdlib_datetime",
            title = "datetime",
            category = DocCategory.STDLIB,
            moduleTag = "datetime",
            signature = "datetime.now() / timedelta / strftime",
            summary = "Work with dates, timestamps, formatting, and time deltas.",
            snippetCode = "from datetime import datetime, timedelta\n\nnow = datetime.now()\ntomorrow = now + timedelta(days=1)\nprint(now.strftime(\"%Y-%m-%d %H:%M\"))",
            tags = listOf("date", "time", "format")
        ),
        PythonDocItem(
            id = "stdlib_collections",
            title = "collections.Counter & deque",
            category = DocCategory.STDLIB,
            moduleTag = "collections",
            signature = "Counter(iterable) / deque(iterable) / defaultdict(factory)",
            summary = "High-level counting maps, double-ended queues, and default-initialized dicts.",
            snippetCode = "from collections import Counter, deque, defaultdict\n\ncounts = Counter(\"abracadabra\").most_common(3)\nq = deque([1, 2, 3])\nq.appendleft(0)",
            tags = listOf("queue", "frequency", "dict")
        ),
        PythonDocItem(
            id = "stdlib_itertools",
            title = "itertools",
            category = DocCategory.STDLIB,
            moduleTag = "itertools",
            signature = "product / permutations / combinations / chain",
            summary = "Memory-efficient iterator building blocks for combinatorics and chaining.",
            snippetCode = "import itertools\n\npairs = list(itertools.combinations([\"A\", \"B\", \"C\"], 2))\nflat = list(itertools.chain([1, 2], [3, 4]))",
            tags = listOf("combinatorics", "generator", "chain")
        ),
        PythonDocItem(
            id = "stdlib_functools",
            title = "functools.lru_cache & reduce",
            category = DocCategory.STDLIB,
            moduleTag = "functools",
            signature = "@functools.lru_cache(maxsize=128) / reduce(fn, iter)",
            summary = "Memoize recursive functions automatically and fold sequences left-to-right.",
            snippetCode = "from functools import lru_cache\n\n@lru_cache(maxsize=64)\ndef fib(n: int) -> int:\n    return n if n < 2 else fib(n - 1) + fib(n - 2)",
            tags = listOf("cache", "memoize", "decorator")
        ),
        PythonDocItem(
            id = "stdlib_pathlib",
            title = "pathlib.Path",
            category = DocCategory.STDLIB,
            moduleTag = "pathlib",
            signature = "Path(path).read_text() / write_text() / glob()",
            summary = "Object-oriented filesystem paths relative to the active workspace.",
            snippetCode = "from pathlib import Path\n\nout = Path(\"output/notes.txt\")\nout.parent.mkdir(parents=True, exist_ok=True)\nout.write_text(\"Saved via pathlib\")",
            tags = listOf("files", "directory", "path")
        ),
        PythonDocItem(
            id = "stdlib_sqlite3",
            title = "sqlite3",
            category = DocCategory.STDLIB,
            moduleTag = "sqlite3",
            signature = "sqlite3.connect(db) -> Connection",
            summary = "Embedded relational SQL database via Android SQLite backend.",
            snippetCode = "import sqlite3\n\nconn = sqlite3.connect(\":memory:\")\ncur = conn.cursor()\ncur.execute(\"CREATE TABLE items (id INTEGER, name TEXT)\")\ncur.execute(\"INSERT INTO items VALUES (?, ?)\", (1, \"PySlate\"))\nprint(cur.execute(\"SELECT * FROM items\").fetchall())\nconn.close()",
            tags = listOf("sql", "database", "query")
        ),
        PythonDocItem(
            id = "stdlib_hashlib",
            title = "hashlib",
            category = DocCategory.STDLIB,
            moduleTag = "hashlib",
            signature = "hashlib.sha256(data).hexdigest() -> str",
            summary = "Compute cryptographic SHA-256, SHA-512, or MD5 digests.",
            snippetCode = "import hashlib\n\ndigest = hashlib.sha256(b\"pyslate\").hexdigest()\nprint(digest)",
            tags = listOf("crypto", "hash", "sha256")
        ),

        // Android & GUI
        PythonDocItem(
            id = "android_toast",
            title = "android.toast",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "android",
            signature = "android.toast(message: str, long: bool = False)",
            summary = "Show a native Android Toast message overlay from any Python script.",
            snippetCode = "import android\n\nandroid.toast(\"Task completed!\", long=False)",
            tags = listOf("ui", "message", "toast")
        ),
        PythonDocItem(
            id = "android_notify",
            title = "android.notify",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "android",
            signature = "android.notify(title: str, message: str, id: int = 1001)",
            summary = "Post a local Android notification into the system shade.",
            snippetCode = "import android\n\nandroid.notify(\"PySlate\", \"Script finished processing records.\")",
            tags = listOf("notification", "alert", "system")
        ),
        PythonDocItem(
            id = "android_vibrate",
            title = "android.vibrate",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "android",
            signature = "android.vibrate(ms: int = 100)",
            summary = "Trigger haptic vibration feedback for a specified millisecond duration.",
            snippetCode = "import android\n\nandroid.vibrate(80)",
            tags = listOf("haptics", "vibration", "feedback")
        ),
        PythonDocItem(
            id = "android_clipboard",
            title = "android.set_clipboard / get_clipboard",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "android",
            signature = "android.set_clipboard(text) / android.get_clipboard() -> str",
            summary = "Read or write plain text directly from the Android system clipboard.",
            snippetCode = "import android\n\nandroid.set_clipboard(\"Copied from Python\")\nprint(\"Clipboard:\", android.get_clipboard())",
            tags = listOf("copy", "paste", "clipboard")
        ),
        PythonDocItem(
            id = "android_device_battery",
            title = "android.device_info & battery_info",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "android",
            signature = "android.device_info() -> dict / android.battery_info() -> dict",
            summary = "Inspect hardware model, Android SDK version, battery percentage, and charging state.",
            snippetCode = "import android\n\ndev = android.device_info()\nbat = android.battery_info()\nprint(dev[\"model\"], f\"SDK {dev['sdk_int']}\", f\"{bat['level']}%\")",
            tags = listOf("hardware", "battery", "telemetry")
        ),
        PythonDocItem(
            id = "android_share_text",
            title = "android.share_text",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "android",
            signature = "android.share_text(text: str, title: str = 'Share')",
            summary = "Launch the Android system Share sheet with text generated by Python.",
            snippetCode = "import android\n\nandroid.share_text(\"Generated report ready\", title=\"Share Output\")",
            tags = listOf("intent", "share", "export")
        ),
        PythonDocItem(
            id = "gui_pygame",
            title = "pygame Interactive Canvas",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "pygame",
            signature = "pygame.display.set_mode((w, h)) + event loop",
            summary = "Render interactive 2D graphics with responsive touch and keyboard input.",
            snippetCode = "import pygame\n\npygame.init()\nscreen = pygame.display.set_mode((480, 640))\npygame.display.set_caption(\"PySlate Canvas\")\nclock = pygame.time.Clock()\nrunning = True\n\nwhile running:\n    for event in pygame.event.get():\n        if event.type == pygame.QUIT:\n            running = False\n    screen.fill((15, 23, 42))\n    pygame.draw.circle(screen, (56, 189, 248), (240, 320), 42)\n    pygame.display.flip()\n    clock.tick(60)\n\npygame.quit()",
            tags = listOf("game", "canvas", "draw", "animation")
        ),
        PythonDocItem(
            id = "gui_pillow",
            title = "PIL.Image & ImageDraw",
            category = DocCategory.ANDROID_GUI,
            moduleTag = "PIL",
            signature = "Image.new(mode, size, color) / ImageDraw.Draw(img)",
            summary = "Generate PNG/JPEG images programmatically and save them to the workspace.",
            snippetCode = "from PIL import Image, ImageDraw\n\nimg = Image.new(\"RGB\", (512, 320), (16, 20, 28))\ndraw = ImageDraw.Draw(img)\ndraw.rectangle([24, 24, 488, 296], outline=(56, 189, 248), width=4)\ndraw.text((160, 148), \"PySlate Pillow\", fill=(248, 250, 252))\nimg.save(\"output.png\")",
            tags = listOf("image", "png", "draw", "poster")
        ),

        // Snippets
        PythonDocItem(
            id = "snip_def",
            title = "Typed Function",
            category = DocCategory.SNIPPETS,
            moduleTag = "snippet",
            signature = "def name(param: type) -> return_type:",
            summary = "Function template with type hints and docstring.",
            snippetCode = "def process_item(name: str, weight: float = 1.0) -> str:\n    \"\"\"Return formatted item summary.\"\"\"\n    return f\"{name} ({weight:.2f})\"",
            tags = listOf("def", "function", "typing")
        ),
        PythonDocItem(
            id = "snip_class",
            title = "Class with __init__",
            category = DocCategory.SNIPPETS,
            moduleTag = "snippet",
            signature = "class Name:",
            summary = "Object-oriented class skeleton with initializer and string repr.",
            snippetCode = "class ServiceClient:\n    def __init__(self, endpoint: str):\n        self.endpoint = endpoint\n\n    def __repr__(self) -> str:\n        return f\"ServiceClient({self.endpoint!r})\"",
            tags = listOf("class", "oop", "init")
        ),
        PythonDocItem(
            id = "snip_dataclass",
            title = "@dataclass Model",
            category = DocCategory.SNIPPETS,
            moduleTag = "dataclasses",
            signature = "@dataclass class Model:",
            summary = "Concise immutable or mutable data container with auto-generated init & eq.",
            snippetCode = "from dataclasses import dataclass\n\n@dataclass\nclass TaskItem:\n    title: str\n    priority: int = 1\n    done: bool = False",
            tags = listOf("dataclass", "model", "struct")
        ),
        PythonDocItem(
            id = "snip_match",
            title = "match / case Pattern",
            category = DocCategory.SNIPPETS,
            moduleTag = "snippet",
            signature = "match subject: case pattern:",
            summary = "Python 3.10+ structural pattern matching with sequence and wildcard arms.",
            snippetCode = "def handle_command(cmd):\n    match cmd:\n        case [\"run\", target]:\n            return f\"Running {target}\"\n        case [\"exit\" | \"quit\"]:\n            return \"Stopping\"\n        case _:\n            return \"Unknown command\"",
            tags = listOf("match", "switch", "pattern")
        ),
        PythonDocItem(
            id = "snip_try_except",
            title = "try / except / finally",
            category = DocCategory.SNIPPETS,
            moduleTag = "snippet",
            signature = "try: ... except Exception as e: ... finally:",
            summary = "Safe exception handling block with cleanup hook.",
            snippetCode = "try:\n    result = risky_operation()\nexcept ValueError as err:\n    print(\"Validation failed:\", err)\nfinally:\n    print(\"Cleanup complete\")",
            tags = listOf("error", "exception", "try")
        ),
        PythonDocItem(
            id = "snip_comprehension",
            title = "List & Dict Comprehensions",
            category = DocCategory.SNIPPETS,
            moduleTag = "snippet",
            signature = "[expr for x in iter if cond]",
            summary = "Idiomatic list and dictionary comprehensions with inline filtering.",
            snippetCode = "squares = [x * x for x in range(10) if x % 2 == 0]\nlookup = {str(k): k * 10 for k in range(1, 5)}",
            tags = listOf("list", "dict", "comprehension")
        ),
        PythonDocItem(
            id = "snip_csv_write",
            title = "CSV Report Writer",
            category = DocCategory.SNIPPETS,
            moduleTag = "csv",
            signature = "csv.writer(file).writerows(...)",
            summary = "Export tabular rows to a CSV file inside the workspace.",
            snippetCode = "import csv\n\nwith open(\"report.csv\", \"w\", newline=\"\", encoding=\"utf-8\") as f:\n    writer = csv.writer(f)\n    writer.writerow([\"name\", \"score\"])\n    writer.writerow([\"Ada\", 99])",
            tags = listOf("csv", "export", "table")
        ),
        PythonDocItem(
            id = "snip_asyncio",
            title = "Asyncio Coroutines",
            category = DocCategory.SNIPPETS,
            moduleTag = "asyncio",
            signature = "async def main(): await asyncio.gather(...)",
            summary = "Run multiple non-blocking async coroutines concurrently.",
            snippetCode = "import asyncio\n\nasync def worker(name: str, delay: float):\n    await asyncio.sleep(delay)\n    return f\"{name} done\"\n\nasync def main():\n    results = await asyncio.gather(worker(\"A\", 0.1), worker(\"B\", 0.2))\n    print(results)\n\nasyncio.run(main())",
            tags = listOf("async", "await", "concurrency")
        )
    )

    fun search(query: String, category: DocCategory = DocCategory.ALL): List<PythonDocItem> {
        val q = query.trim().lowercase()
        return items.filter { item ->
            val catMatch = category == DocCategory.ALL || item.category == category
            if (!catMatch) return@filter false
            if (q.isEmpty()) return@filter true
            item.title.lowercase().contains(q) ||
                item.moduleTag.lowercase().contains(q) ||
                item.signature.lowercase().contains(q) ||
                item.summary.lowercase().contains(q) ||
                item.tags.any { it.lowercase().contains(q) }
        }
    }
}
