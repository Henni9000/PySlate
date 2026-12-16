package de.henni9000.editor

enum class CompletionSuggestionKind {
    KEYWORD,
    FUNCTION,
    METHOD,
    FIELD,
    CLASS,
    MODULE,
    VARIABLE,
    SNIPPET
}

data class CompletionMemberSpec(
    val name: String,
    val signature: String,
    val kind: CompletionSuggestionKind = CompletionSuggestionKind.FUNCTION,
    val docSummary: String = "",
    val insertSuffix: String = if (kind == CompletionSuggestionKind.FUNCTION || kind == CompletionSuggestionKind.METHOD) "()" else ""
)

data class SnippetSpec(
    val trigger: String,
    val title: String,
    val summary: String,
    val code: String
)

object PythonCompletionCatalog {

    val KEYWORDS: List<String> = listOf(
        "False", "None", "True", "and", "as", "assert", "async", "await",
        "break", "class", "continue", "def", "del", "elif", "else", "except",
        "finally", "for", "from", "global", "if", "import", "in", "is",
        "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try",
        "while", "with", "yield", "match", "case"
    )

    val BUILTIN_FUNCTIONS: List<CompletionMemberSpec> = listOf(
        CompletionMemberSpec("print", "print(*objects, sep=' ', end='\\n')", CompletionSuggestionKind.FUNCTION, "Print values to output", "()"),
        CompletionMemberSpec("len", "len(s) -> int", CompletionSuggestionKind.FUNCTION, "Length of sequence or mapping", "()"),
        CompletionMemberSpec("range", "range(start, stop[, step]) -> range", CompletionSuggestionKind.FUNCTION, "Immutable integer progression", "()"),
        CompletionMemberSpec("enumerate", "enumerate(iterable, start=0)", CompletionSuggestionKind.FUNCTION, "Yield (index, item) pairs", "()"),
        CompletionMemberSpec("zip", "zip(*iterables, strict=False)", CompletionSuggestionKind.FUNCTION, "Pair items across iterables", "()"),
        CompletionMemberSpec("sorted", "sorted(iterable, key=None, reverse=False)", CompletionSuggestionKind.FUNCTION, "Return sorted list", "()"),
        CompletionMemberSpec("reversed", "reversed(seq)", CompletionSuggestionKind.FUNCTION, "Reverse iterator", "()"),
        CompletionMemberSpec("sum", "sum(iterable, start=0)", CompletionSuggestionKind.FUNCTION, "Sum numeric iterable", "()"),
        CompletionMemberSpec("min", "min(iterable)", CompletionSuggestionKind.FUNCTION, "Smallest item", "()"),
        CompletionMemberSpec("max", "max(iterable)", CompletionSuggestionKind.FUNCTION, "Largest item", "()"),
        CompletionMemberSpec("abs", "abs(x)", CompletionSuggestionKind.FUNCTION, "Absolute value", "()"),
        CompletionMemberSpec("round", "round(number[, ndigits])", CompletionSuggestionKind.FUNCTION, "Round numeric value", "()"),
        CompletionMemberSpec("pow", "pow(base, exp[, mod])", CompletionSuggestionKind.FUNCTION, "Exponentiation", "()"),
        CompletionMemberSpec("divmod", "divmod(a, b) -> (q, r)", CompletionSuggestionKind.FUNCTION, "Quotient and remainder", "()"),
        CompletionMemberSpec("map", "map(func, iterable)", CompletionSuggestionKind.FUNCTION, "Apply func lazily", "()"),
        CompletionMemberSpec("filter", "filter(func, iterable)", CompletionSuggestionKind.FUNCTION, "Keep matching items", "()"),
        CompletionMemberSpec("any", "any(iterable) -> bool", CompletionSuggestionKind.FUNCTION, "True if any element truthy", "()"),
        CompletionMemberSpec("all", "all(iterable) -> bool", CompletionSuggestionKind.FUNCTION, "True if all elements truthy", "()"),
        CompletionMemberSpec("isinstance", "isinstance(obj, classinfo) -> bool", CompletionSuggestionKind.FUNCTION, "Check object class", "()"),
        CompletionMemberSpec("issubclass", "issubclass(cls, classinfo) -> bool", CompletionSuggestionKind.FUNCTION, "Check subclass relation", "()"),
        CompletionMemberSpec("hasattr", "hasattr(obj, name) -> bool", CompletionSuggestionKind.FUNCTION, "Check attribute existence", "()"),
        CompletionMemberSpec("getattr", "getattr(obj, name[, default])", CompletionSuggestionKind.FUNCTION, "Read dynamic attribute", "()"),
        CompletionMemberSpec("setattr", "setattr(obj, name, value)", CompletionSuggestionKind.FUNCTION, "Write dynamic attribute", "()"),
        CompletionMemberSpec("open", "open(file, mode='r')", CompletionSuggestionKind.FUNCTION, "Open workspace or local file", "()"),
        CompletionMemberSpec("input", "input(prompt='') -> str", CompletionSuggestionKind.FUNCTION, "Read interactive terminal line", "()"),
        CompletionMemberSpec("int", "int(x=0) -> int", CompletionSuggestionKind.FUNCTION, "Convert to integer", "()"),
        CompletionMemberSpec("float", "float(x=0.0) -> float", CompletionSuggestionKind.FUNCTION, "Convert to float", "()"),
        CompletionMemberSpec("str", "str(object='') -> str", CompletionSuggestionKind.FUNCTION, "Convert to string", "()"),
        CompletionMemberSpec("bool", "bool(x=False) -> bool", CompletionSuggestionKind.FUNCTION, "Convert to boolean", "()"),
        CompletionMemberSpec("list", "list(iterable=()) -> list", CompletionSuggestionKind.FUNCTION, "Construct mutable list", "()"),
        CompletionMemberSpec("dict", "dict(**kwargs) -> dict", CompletionSuggestionKind.FUNCTION, "Construct mapping", "()"),
        CompletionMemberSpec("set", "set(iterable=()) -> set", CompletionSuggestionKind.FUNCTION, "Construct unique set", "()"),
        CompletionMemberSpec("tuple", "tuple(iterable=()) -> tuple", CompletionSuggestionKind.FUNCTION, "Construct immutable tuple", "()"),
        CompletionMemberSpec("next", "next(iterator[, default])", CompletionSuggestionKind.FUNCTION, "Advance iterator/generator", "()"),
        CompletionMemberSpec("iter", "iter(object)", CompletionSuggestionKind.FUNCTION, "Obtain iterator", "()"),
        CompletionMemberSpec("callable", "callable(object) -> bool", CompletionSuggestionKind.FUNCTION, "Check if callable", "()"),
        CompletionMemberSpec("repr", "repr(object) -> str", CompletionSuggestionKind.FUNCTION, "Developer string repr", "()"),
        CompletionMemberSpec("chr", "chr(i) -> str", CompletionSuggestionKind.FUNCTION, "Unicode char from codepoint", "()"),
        CompletionMemberSpec("ord", "ord(c) -> int", CompletionSuggestionKind.FUNCTION, "Codepoint from char", "()"),
        CompletionMemberSpec("hex", "hex(x) -> str", CompletionSuggestionKind.FUNCTION, "Hexadecimal string", "()"),
        CompletionMemberSpec("bin", "bin(x) -> str", CompletionSuggestionKind.FUNCTION, "Binary string", "()"),
        CompletionMemberSpec("type", "type(object)", CompletionSuggestionKind.FUNCTION, "Return object type", "()"),
        CompletionMemberSpec("super", "super()", CompletionSuggestionKind.FUNCTION, "Access superclass methods", "()"),
        CompletionMemberSpec("dir", "dir([object]) -> list[str]", CompletionSuggestionKind.FUNCTION, "List object attributes", "()"),
        CompletionMemberSpec("vars", "vars([object]) -> dict", CompletionSuggestionKind.FUNCTION, "Object __dict__ fields", "()")
    )

    val STDLIB_MODULES: List<String> = listOf(
        "PIL", "android", "argparse", "asyncio", "base64", "bisect", "cmath", "codecs",
        "collections", "collections.abc", "contextlib", "copy", "csv", "dataclasses",
        "datetime", "decimal", "difflib", "email", "email.utils", "enum", "errno",
        "fnmatch", "fractions", "functools", "gc", "glob", "gzip", "hashlib", "heapq",
        "hmac", "html", "html.parser", "http", "http.client", "importlib", "importlib.metadata",
        "importlib.util", "inspect", "io", "ipaddress", "itertools", "json", "keyword",
        "linecache", "locale", "logging", "math", "matplotlib", "matplotlib.pyplot", "mimetypes",
        "numpy", "numpy.linalg", "numpy.random", "operator", "os", "os.path", "pathlib", "pickle",
        "platform", "pprint", "pygame", "pygame.display", "pygame.draw", "pygame.event",
        "pygame.font", "pygame.gfxdraw", "pygame.image", "pygame.math", "pygame.mouse",
        "pygame.sprite", "pygame.time", "pygame.transform", "queue", "random", "re", "requests", "secrets",
        "shutil", "socket", "sqlite3", "statistics", "struct", "subprocess", "sys", "tempfile",
        "threading", "time", "traceback", "types", "typing", "unicodedata", "unittest", "urllib",
        "uuid", "warnings", "weakref", "xml", "xml.etree", "xml.etree.ElementTree", "yaml", "zipfile", "zlib"
    )

    val TYPE_MEMBERS: Map<String, List<CompletionMemberSpec>> = mapOf(
        "str" to listOf(
            CompletionMemberSpec("strip", "str.strip([chars]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lstrip", "str.lstrip([chars]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rstrip", "str.rstrip([chars]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("split", "str.split(sep=None, maxsplit=-1) -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rsplit", "str.rsplit(sep=None, maxsplit=-1) -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("splitlines", "str.splitlines() -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("join", "str.join(iterable) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("replace", "str.replace(old, new[, count]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lower", "str.lower() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("upper", "str.upper() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("title", "str.title() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("capitalize", "str.capitalize() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("startswith", "str.startswith(prefix) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("endswith", "str.endswith(suffix) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("find", "str.find(sub) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "str.index(sub) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("count", "str.count(sub) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("format", "str.format(*args, **kwargs) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isdigit", "str.isdigit() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalpha", "str.isalpha() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalnum", "str.isalnum() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("encode", "str.encode(encoding='utf-8') -> bytes", CompletionSuggestionKind.METHOD)
        ),
        "list" to listOf(
            CompletionMemberSpec("append", "list.append(obj)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("extend", "list.extend(iterable)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("insert", "list.insert(index, obj)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pop", "list.pop(index=-1)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("remove", "list.remove(value)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clear", "list.clear()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("sort", "list.sort(key=None, reverse=False)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("reverse", "list.reverse()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "list.copy() -> list", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "list.index(value) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("count", "list.count(value) -> int", CompletionSuggestionKind.METHOD)
        ),
        "dict" to listOf(
            CompletionMemberSpec("get", "dict.get(key, default=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("keys", "dict.keys()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("values", "dict.values()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("items", "dict.items()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("update", "dict.update(other)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("setdefault", "dict.setdefault(key, default=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pop", "dict.pop(key[, default])", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clear", "dict.clear()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "dict.copy() -> dict", CompletionSuggestionKind.METHOD)
        ),
        "set" to listOf(
            CompletionMemberSpec("add", "set.add(elem)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("remove", "set.remove(elem)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("discard", "set.discard(elem)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("union", "set.union(*others) -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("intersection", "set.intersection(*others) -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("difference", "set.difference(*others) -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clear", "set.clear()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "set.copy() -> set", CompletionSuggestionKind.METHOD)
        ),
        "pathlib.Path" to listOf(
            CompletionMemberSpec("exists", "Path.exists() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("is_file", "Path.is_file() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("is_dir", "Path.is_dir() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("read_text", "Path.read_text() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("write_text", "Path.write_text(data)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("mkdir", "Path.mkdir(parents=False, exist_ok=False)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("iterdir", "Path.iterdir()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("glob", "Path.glob(pattern)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("joinpath", "Path.joinpath(*other) -> Path", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("name", "Path.name -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("stem", "Path.stem -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("suffix", "Path.suffix -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("parent", "Path.parent -> Path", CompletionSuggestionKind.FIELD, "", "")
        ),
        "sqlite3.Connection" to listOf(
            CompletionMemberSpec("cursor", "Connection.cursor() -> Cursor", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("execute", "Connection.execute(sql, parameters=())", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("commit", "Connection.commit()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rollback", "Connection.rollback()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("close", "Connection.close()", CompletionSuggestionKind.METHOD)
        ),
        "sqlite3.Cursor" to listOf(
            CompletionMemberSpec("execute", "Cursor.execute(sql, parameters=())", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("executemany", "Cursor.executemany(sql, seq_of_parameters)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fetchone", "Cursor.fetchone() -> tuple | None", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fetchall", "Cursor.fetchall() -> list[tuple]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fetchmany", "Cursor.fetchmany(size=1) -> list[tuple]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("close", "Cursor.close()", CompletionSuggestionKind.METHOD)
        ),
        "io.StringIO" to listOf(
            CompletionMemberSpec("write", "StringIO.write(s)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("read", "StringIO.read(size=-1) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("getvalue", "StringIO.getvalue() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("seek", "StringIO.seek(offset)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("close", "StringIO.close()", CompletionSuggestionKind.METHOD)
        ),
        "collections.Counter" to listOf(
            CompletionMemberSpec("most_common", "Counter.most_common([n]) -> list[tuple]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("elements", "Counter.elements()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("update", "Counter.update(iterable)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("total", "Counter.total() -> int", CompletionSuggestionKind.METHOD)
        ),
        "collections.deque" to listOf(
            CompletionMemberSpec("append", "deque.append(x)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("appendleft", "deque.appendleft(x)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pop", "deque.pop()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("popleft", "deque.popleft()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("extend", "deque.extend(iterable)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rotate", "deque.rotate(n=1)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clear", "deque.clear()", CompletionSuggestionKind.METHOD)
        ),
        "pygame.Surface" to listOf(
            CompletionMemberSpec("fill", "Surface.fill(color)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("blit", "Surface.blit(source, dest)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("convert_alpha", "Surface.convert_alpha() -> Surface", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("get_size", "Surface.get_size() -> (w, h)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("get_width", "Surface.get_width() -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("get_height", "Surface.get_height() -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("get_rect", "Surface.get_rect(**kwargs) -> Rect", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("get_frect", "Surface.get_frect(**kwargs) -> FRect", CompletionSuggestionKind.METHOD)
        ),
        "pygame.math.Vector2" to listOf(
            CompletionMemberSpec("distance_to", "Vector2.distance_to(other) -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clamp_magnitude", "Vector2.clamp_magnitude(max_length) -> Vector2", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clamp_magnitude_ip", "Vector2.clamp_magnitude_ip(max_length)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("normalize", "Vector2.normalize() -> Vector2", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("length", "Vector2.length() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("length_squared", "Vector2.length_squared() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("dot", "Vector2.dot(other) -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("x", "Vector2.x -> float", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("y", "Vector2.y -> float", CompletionSuggestionKind.FIELD, "", "")
        ),
        "numpy.ndarray" to listOf(
            CompletionMemberSpec("shape", "ndarray.shape -> tuple[int, ...]", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("ndim", "ndarray.ndim -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("size", "ndarray.size -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("dtype", "ndarray.dtype -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("T", "ndarray.T -> ndarray", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("tolist", "ndarray.tolist() -> list", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("reshape", "ndarray.reshape(*shape) -> ndarray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("flatten", "ndarray.flatten() -> ndarray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "ndarray.copy() -> ndarray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("mean", "ndarray.mean() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("std", "ndarray.std() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("sum", "ndarray.sum() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("min", "ndarray.min() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("max", "ndarray.max() -> float", CompletionSuggestionKind.METHOD)
        ),
        "PIL.Image.Image" to listOf(
            CompletionMemberSpec("save", "Image.save(fp, format=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("resize", "Image.resize(size)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("crop", "Image.crop(box)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rotate", "Image.rotate(angle)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("convert", "Image.convert(mode)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "Image.copy()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("size", "Image.size -> (width, height)", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("width", "Image.width -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("height", "Image.height -> int", CompletionSuggestionKind.FIELD, "", "")
        ),
        "PIL.ImageDraw.ImageDraw" to listOf(
            CompletionMemberSpec("rectangle", "draw.rectangle(xy, fill=None, outline=None, width=1)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("ellipse", "draw.ellipse(xy, fill=None, outline=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("circle", "draw.circle(xy, radius, fill=None, outline=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("line", "draw.line(xy, fill=None, width=1)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("polygon", "draw.polygon(xy, fill=None, outline=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("text", "draw.text(xy, text, fill=None)", CompletionSuggestionKind.METHOD)
        ),
        "requests.Response" to listOf(
            CompletionMemberSpec("status_code", "Response.status_code -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("text", "Response.text -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("content", "Response.content -> bytes", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("json", "Response.json() -> Any", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("headers", "Response.headers -> CaseInsensitiveDict", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("ok", "Response.ok -> bool", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("url", "Response.url -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("raise_for_status", "Response.raise_for_status()", CompletionSuggestionKind.METHOD)
        ),
        "re.Pattern" to listOf(
            CompletionMemberSpec("search", "Pattern.search(string[, pos, endpos]) -> Match | None", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("match", "Pattern.match(string[, pos, endpos]) -> Match | None", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fullmatch", "Pattern.fullmatch(string[, pos, endpos]) -> Match | None", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("split", "Pattern.split(string, maxsplit=0) -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("findall", "Pattern.findall(string) -> list", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("sub", "Pattern.sub(repl, string, count=0) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pattern", "Pattern.pattern -> str", CompletionSuggestionKind.FIELD, "", "")
        ),
        "re.Match" to listOf(
            CompletionMemberSpec("group", "Match.group([group1, ...])", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("groups", "Match.groups(default=None) -> tuple", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("groupdict", "Match.groupdict(default=None) -> dict", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("start", "Match.start([group]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("end", "Match.end([group]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("span", "Match.span([group]) -> (int, int)", CompletionSuggestionKind.METHOD)
        ),
        "io.TextIOWrapper" to listOf(
            CompletionMemberSpec("read", "file.read(size=-1) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("readline", "file.readline(size=-1) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("readlines", "file.readlines(hint=-1) -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("write", "file.write(s) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("writelines", "file.writelines(lines)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("close", "file.close()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("seek", "file.seek(offset, whence=0) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("flush", "file.flush()", CompletionSuggestionKind.METHOD)
        ),
        "bytes" to listOf(
            CompletionMemberSpec("decode", "bytes.decode(encoding='utf-8') -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("hex", "bytes.hex() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("startswith", "bytes.startswith(prefix) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("endswith", "bytes.endswith(suffix) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("strip", "bytes.strip() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lstrip", "bytes.lstrip() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rstrip", "bytes.rstrip() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("split", "bytes.split(sep=None) -> list[bytes]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("replace", "bytes.replace(old, new) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("find", "bytes.find(sub) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("count", "bytes.count(sub) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("join", "bytes.join(iterable) -> bytes", CompletionSuggestionKind.METHOD)
        ),
        "numpy.ndarray" to listOf(
            CompletionMemberSpec("shape", "ndarray.shape: tuple", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("ndim", "ndarray.ndim: int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("size", "ndarray.size: int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("dtype", "ndarray.dtype: str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("T", "ndarray.T: ndarray", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("tolist", "ndarray.tolist() -> list", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "ndarray.copy() -> ndarray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("reshape", "ndarray.reshape(*shape) -> ndarray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("flatten", "ndarray.flatten() -> ndarray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("mean", "ndarray.mean() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("std", "ndarray.std() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("var", "ndarray.var() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("sum", "ndarray.sum() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("min", "ndarray.min() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("max", "ndarray.max() -> float", CompletionSuggestionKind.METHOD)
        )
    )

    val MODULE_MEMBERS: Map<String, List<CompletionMemberSpec>> = mapOf(
        "numpy" to listOf(
            CompletionMemberSpec("array", "numpy.array(object, dtype=None) -> ndarray"),
            CompletionMemberSpec("asarray", "numpy.asarray(a, dtype=None) -> ndarray"),
            CompletionMemberSpec("zeros", "numpy.zeros(shape, dtype=float) -> ndarray"),
            CompletionMemberSpec("ones", "numpy.ones(shape, dtype=float) -> ndarray"),
            CompletionMemberSpec("full", "numpy.full(shape, fill_value) -> ndarray"),
            CompletionMemberSpec("empty", "numpy.empty(shape) -> ndarray"),
            CompletionMemberSpec("arange", "numpy.arange([start,] stop[, step]) -> ndarray"),
            CompletionMemberSpec("linspace", "numpy.linspace(start, stop, num=50) -> ndarray"),
            CompletionMemberSpec("eye", "numpy.eye(N) -> ndarray"),
            CompletionMemberSpec("dot", "numpy.dot(a, b) -> Any"),
            CompletionMemberSpec("matmul", "numpy.matmul(a, b) -> Any"),
            CompletionMemberSpec("reshape", "numpy.reshape(a, newshape) -> ndarray"),
            CompletionMemberSpec("transpose", "numpy.transpose(a) -> ndarray"),
            CompletionMemberSpec("mean", "numpy.mean(a) -> float"),
            CompletionMemberSpec("std", "numpy.std(a) -> float"),
            CompletionMemberSpec("var", "numpy.var(a) -> float"),
            CompletionMemberSpec("sum", "numpy.sum(a) -> float"),
            CompletionMemberSpec("min", "numpy.min(a) -> float"),
            CompletionMemberSpec("max", "numpy.max(a) -> float"),
            CompletionMemberSpec("sin", "numpy.sin(x) -> ndarray"),
            CompletionMemberSpec("cos", "numpy.cos(x) -> ndarray"),
            CompletionMemberSpec("tan", "numpy.tan(x) -> ndarray"),
            CompletionMemberSpec("exp", "numpy.exp(x) -> ndarray"),
            CompletionMemberSpec("log", "numpy.log(x) -> ndarray"),
            CompletionMemberSpec("sqrt", "numpy.sqrt(x) -> ndarray"),
            CompletionMemberSpec("abs", "numpy.abs(x) -> ndarray"),
            CompletionMemberSpec("pi", "numpy.pi", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("e", "numpy.e", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("random", "numpy.random submodule", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("linalg", "numpy.linalg submodule", CompletionSuggestionKind.MODULE, "", "")
        ),
        "numpy.random" to listOf(
            CompletionMemberSpec("seed", "numpy.random.seed(seed)"),
            CompletionMemberSpec("rand", "numpy.random.rand(*d) -> ndarray"),
            CompletionMemberSpec("randn", "numpy.random.randn(*d) -> ndarray"),
            CompletionMemberSpec("randint", "numpy.random.randint(low, high=None, size=None)")
        ),
        "numpy.linalg" to listOf(
            CompletionMemberSpec("norm", "numpy.linalg.norm(x) -> float"),
            CompletionMemberSpec("inv", "numpy.linalg.inv(a) -> ndarray"),
            CompletionMemberSpec("det", "numpy.linalg.det(a) -> float")
        ),
        "math" to listOf(
            CompletionMemberSpec("sqrt", "math.sqrt(x) -> float"),
            CompletionMemberSpec("sin", "math.sin(x) -> float"),
            CompletionMemberSpec("cos", "math.cos(x) -> float"),
            CompletionMemberSpec("tan", "math.tan(x) -> float"),
            CompletionMemberSpec("atan2", "math.atan2(y, x) -> float"),
            CompletionMemberSpec("floor", "math.floor(x) -> int"),
            CompletionMemberSpec("ceil", "math.ceil(x) -> int"),
            CompletionMemberSpec("fabs", "math.fabs(x) -> float"),
            CompletionMemberSpec("pow", "math.pow(x, y) -> float"),
            CompletionMemberSpec("log", "math.log(x[, base]) -> float"),
            CompletionMemberSpec("log10", "math.log10(x) -> float"),
            CompletionMemberSpec("log2", "math.log2(x) -> float"),
            CompletionMemberSpec("exp", "math.exp(x) -> float"),
            CompletionMemberSpec("gcd", "math.gcd(*integers) -> int"),
            CompletionMemberSpec("lcm", "math.lcm(*integers) -> int"),
            CompletionMemberSpec("factorial", "math.factorial(n) -> int"),
            CompletionMemberSpec("comb", "math.comb(n, k) -> int"),
            CompletionMemberSpec("perm", "math.perm(n, k=None) -> int"),
            CompletionMemberSpec("degrees", "math.degrees(x) -> float"),
            CompletionMemberSpec("radians", "math.radians(x) -> float"),
            CompletionMemberSpec("hypot", "math.hypot(*coords) -> float"),
            CompletionMemberSpec("isclose", "math.isclose(a, b) -> bool"),
            CompletionMemberSpec("pi", "math.pi = 3.14159265...", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("e", "math.e = 2.7182818...", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("tau", "math.tau = 6.2831853...", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("inf", "math.inf", CompletionSuggestionKind.FIELD, "", "")
        ),
        "json" to listOf(
            CompletionMemberSpec("loads", "json.loads(s) -> Any"),
            CompletionMemberSpec("dumps", "json.dumps(obj, indent=None) -> str"),
            CompletionMemberSpec("load", "json.load(fp) -> Any"),
            CompletionMemberSpec("dump", "json.dump(obj, fp, indent=None)")
        ),
        "os" to listOf(
            CompletionMemberSpec("path", "os.path submodule", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("listdir", "os.listdir(path='.') -> list[str]"),
            CompletionMemberSpec("getcwd", "os.getcwd() -> str"),
            CompletionMemberSpec("chdir", "os.chdir(path)"),
            CompletionMemberSpec("makedirs", "os.makedirs(name, exist_ok=False)"),
            CompletionMemberSpec("mkdir", "os.mkdir(path)"),
            CompletionMemberSpec("remove", "os.remove(path)"),
            CompletionMemberSpec("rename", "os.rename(src, dst)"),
            CompletionMemberSpec("getenv", "os.getenv(key, default=None) -> str | None"),
            CompletionMemberSpec("environ", "os.environ mapping", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("name", "os.name -> str", CompletionSuggestionKind.FIELD, "", "")
        ),
        "os.path" to listOf(
            CompletionMemberSpec("join", "os.path.join(*paths) -> str"),
            CompletionMemberSpec("exists", "os.path.exists(path) -> bool"),
            CompletionMemberSpec("isfile", "os.path.isfile(path) -> bool"),
            CompletionMemberSpec("isdir", "os.path.isdir(path) -> bool"),
            CompletionMemberSpec("basename", "os.path.basename(path) -> str"),
            CompletionMemberSpec("dirname", "os.path.dirname(path) -> str"),
            CompletionMemberSpec("abspath", "os.path.abspath(path) -> str"),
            CompletionMemberSpec("splitext", "os.path.splitext(path) -> (root, ext)")
        ),
        "sys" to listOf(
            CompletionMemberSpec("version", "sys.version -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("platform", "sys.platform -> str", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("path", "sys.path -> list[str]", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("argv", "sys.argv -> list[str]", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("exit", "sys.exit(code=0)"),
            CompletionMemberSpec("getrecursionlimit", "sys.getrecursionlimit() -> int")
        ),
        "re" to listOf(
            CompletionMemberSpec("search", "re.search(pattern, string)"),
            CompletionMemberSpec("match", "re.match(pattern, string)"),
            CompletionMemberSpec("fullmatch", "re.fullmatch(pattern, string)"),
            CompletionMemberSpec("findall", "re.findall(pattern, string) -> list"),
            CompletionMemberSpec("sub", "re.sub(pattern, repl, string) -> str"),
            CompletionMemberSpec("split", "re.split(pattern, string) -> list[str]"),
            CompletionMemberSpec("compile", "re.compile(pattern)"),
            CompletionMemberSpec("IGNORECASE", "re.IGNORECASE flag", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("MULTILINE", "re.MULTILINE flag", CompletionSuggestionKind.FIELD, "", "")
        ),
        "random" to listOf(
            CompletionMemberSpec("randint", "random.randint(a, b) -> int"),
            CompletionMemberSpec("randrange", "random.randrange(start, stop[, step]) -> int"),
            CompletionMemberSpec("random", "random.random() -> float"),
            CompletionMemberSpec("uniform", "random.uniform(a, b) -> float"),
            CompletionMemberSpec("choice", "random.choice(seq)"),
            CompletionMemberSpec("choices", "random.choices(population, k=1) -> list"),
            CompletionMemberSpec("sample", "random.sample(population, k) -> list"),
            CompletionMemberSpec("shuffle", "random.shuffle(x)"),
            CompletionMemberSpec("seed", "random.seed(a=None)")
        ),
        "datetime" to listOf(
            CompletionMemberSpec("datetime", "datetime.datetime(year, month, day, ...)", CompletionSuggestionKind.CLASS, "", ""),
            CompletionMemberSpec("date", "datetime.date(year, month, day)", CompletionSuggestionKind.CLASS, "", ""),
            CompletionMemberSpec("timedelta", "datetime.timedelta(days=0, seconds=0, ...)", CompletionSuggestionKind.CLASS, "", ""),
            CompletionMemberSpec("timezone", "datetime.timezone", CompletionSuggestionKind.CLASS, "", "")
        ),
        "datetime.datetime" to listOf(
            CompletionMemberSpec("now", "datetime.now() -> datetime"),
            CompletionMemberSpec("utcnow", "datetime.utcnow() -> datetime"),
            CompletionMemberSpec("strptime", "datetime.strptime(date_string, format)"),
            CompletionMemberSpec("fromtimestamp", "datetime.fromtimestamp(ts)")
        ),
        "time" to listOf(
            CompletionMemberSpec("time", "time.time() -> float"),
            CompletionMemberSpec("sleep", "time.sleep(seconds)"),
            CompletionMemberSpec("perf_counter", "time.perf_counter() -> float"),
            CompletionMemberSpec("monotonic", "time.monotonic() -> float"),
            CompletionMemberSpec("strftime", "time.strftime(format[, t]) -> str")
        ),
        "collections" to listOf(
            CompletionMemberSpec("Counter", "Counter(iterable)", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("deque", "deque(iterable=())", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("defaultdict", "defaultdict(default_factory)", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("OrderedDict", "OrderedDict()", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("namedtuple", "namedtuple(typename, field_names)")
        ),
        "itertools" to listOf(
            CompletionMemberSpec("product", "itertools.product(*iterables, repeat=1)"),
            CompletionMemberSpec("permutations", "itertools.permutations(iterable, r=None)"),
            CompletionMemberSpec("combinations", "itertools.combinations(iterable, r)"),
            CompletionMemberSpec("chain", "itertools.chain(*iterables)"),
            CompletionMemberSpec("cycle", "itertools.cycle(iterable)"),
            CompletionMemberSpec("repeat", "itertools.repeat(object[, times])"),
            CompletionMemberSpec("islice", "itertools.islice(iterable, stop)"),
            CompletionMemberSpec("accumulate", "itertools.accumulate(iterable)"),
            CompletionMemberSpec("groupby", "itertools.groupby(iterable, key=None)")
        ),
        "functools" to listOf(
            CompletionMemberSpec("reduce", "functools.reduce(function, iterable[, initializer])"),
            CompletionMemberSpec("partial", "functools.partial(func, *args, **kwargs)"),
            CompletionMemberSpec("lru_cache", "functools.lru_cache(maxsize=128)"),
            CompletionMemberSpec("cache", "functools.cache(user_function)"),
            CompletionMemberSpec("wraps", "functools.wraps(wrapped)")
        ),
        "dataclasses" to listOf(
            CompletionMemberSpec("dataclass", "@dataclass decorator", CompletionSuggestionKind.FUNCTION, "", ""),
            CompletionMemberSpec("field", "field(default=..., default_factory=...)"),
            CompletionMemberSpec("asdict", "asdict(instance) -> dict"),
            CompletionMemberSpec("astuple", "astuple(instance) -> tuple")
        ),
        "pathlib" to listOf(
            CompletionMemberSpec("Path", "pathlib.Path(*args)", CompletionSuggestionKind.CLASS)
        ),
        "sqlite3" to listOf(
            CompletionMemberSpec("connect", "sqlite3.connect(database) -> Connection")
        ),
        "android" to listOf(
            CompletionMemberSpec("toast", "android.toast(message, long=False)", CompletionSuggestionKind.FUNCTION, "Show Android Toast"),
            CompletionMemberSpec("notify", "android.notify(title, body, channel_id='...') -> bool", CompletionSuggestionKind.FUNCTION, "Post local Android notification"),
            CompletionMemberSpec("vibrate", "android.vibrate(ms=120) -> bool", CompletionSuggestionKind.FUNCTION, "Trigger device haptic pulse"),
            CompletionMemberSpec("set_clipboard", "android.set_clipboard(text) -> bool", CompletionSuggestionKind.FUNCTION, "Copy text to Android clipboard"),
            CompletionMemberSpec("get_clipboard", "android.get_clipboard() -> str", CompletionSuggestionKind.FUNCTION, "Read Android clipboard text"),
            CompletionMemberSpec("battery_info", "android.battery_info() -> dict", CompletionSuggestionKind.FUNCTION, "Read battery % and charging state"),
            CompletionMemberSpec("device_info", "android.device_info() -> dict", CompletionSuggestionKind.FUNCTION, "Read model, SDK level, and brand"),
            CompletionMemberSpec("share_text", "android.share_text(text, title='Share') -> bool", CompletionSuggestionKind.FUNCTION, "Open Android share chooser")
        ),
        "pygame" to listOf(
            CompletionMemberSpec("init", "pygame.init()"),
            CompletionMemberSpec("quit", "pygame.quit()"),
            CompletionMemberSpec("display", "pygame.display module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("draw", "pygame.draw module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("gfxdraw", "pygame.gfxdraw module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("event", "pygame.event module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("time", "pygame.time module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("image", "pygame.image module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("math", "pygame.math module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("sprite", "pygame.sprite module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("transform", "pygame.transform module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("font", "pygame.font module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("mouse", "pygame.mouse module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("Rect", "pygame.Rect(x, y, w, h)", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("Surface", "pygame.Surface((w, h))", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("Color", "pygame.Color(r, g, b[, a])", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("RESIZABLE", "pygame.RESIZABLE display flag", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("QUIT", "pygame.QUIT event type", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("VIDEORESIZE", "pygame.VIDEORESIZE event type", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("KEYDOWN", "pygame.KEYDOWN event type", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("K_SPACE", "pygame.K_SPACE key constant", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("K_ESCAPE", "pygame.K_ESCAPE key constant", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("MOUSEBUTTONDOWN", "pygame.MOUSEBUTTONDOWN event type", CompletionSuggestionKind.FIELD, "", "")
        ),
        "pygame.display" to listOf(
            CompletionMemberSpec("set_mode", "pygame.display.set_mode((w, h), flags=0) -> Surface"),
            CompletionMemberSpec("set_caption", "pygame.display.set_caption(title)"),
            CompletionMemberSpec("set_icon", "pygame.display.set_icon(surface)"),
            CompletionMemberSpec("get_current_refresh_rate", "pygame.display.get_current_refresh_rate() -> int"),
            CompletionMemberSpec("flip", "pygame.display.flip()"),
            CompletionMemberSpec("update", "pygame.display.update()")
        ),
        "pygame.draw" to listOf(
            CompletionMemberSpec("rect", "pygame.draw.rect(surface, color, rect, width=0)"),
            CompletionMemberSpec("circle", "pygame.draw.circle(surface, color, center, radius, width=0)"),
            CompletionMemberSpec("line", "pygame.draw.line(surface, color, start_pos, end_pos, width=1)"),
            CompletionMemberSpec("polygon", "pygame.draw.polygon(surface, color, points, width=0)"),
            CompletionMemberSpec("ellipse", "pygame.draw.ellipse(surface, color, rect, width=0)")
        ),
        "pygame.gfxdraw" to listOf(
            CompletionMemberSpec("circle", "pygame.gfxdraw.circle(surface, x, y, r, color)"),
            CompletionMemberSpec("aacircle", "pygame.gfxdraw.aacircle(surface, x, y, r, color)"),
            CompletionMemberSpec("filled_circle", "pygame.gfxdraw.filled_circle(surface, x, y, r, color)"),
            CompletionMemberSpec("pixel", "pygame.gfxdraw.pixel(surface, x, y, color)"),
            CompletionMemberSpec("line", "pygame.gfxdraw.line(surface, x1, y1, x2, y2, color)"),
            CompletionMemberSpec("rectangle", "pygame.gfxdraw.rectangle(surface, rect, color)")
        ),
        "pygame.math" to listOf(
            CompletionMemberSpec("Vector2", "pygame.math.Vector2(x=0, y=0)", CompletionSuggestionKind.CLASS)
        ),
        "pygame.math.Vector2" to listOf(
            CompletionMemberSpec("distance_to", "Vector2.distance_to(other) -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clamp_magnitude", "Vector2.clamp_magnitude(max_length) -> Vector2", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clamp_magnitude_ip", "Vector2.clamp_magnitude_ip(max_length)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("normalize", "Vector2.normalize() -> Vector2", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("length", "Vector2.length() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("x", "Vector2.x -> float", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("y", "Vector2.y -> float", CompletionSuggestionKind.FIELD, "", "")
        ),
        "pygame.sprite" to listOf(
            CompletionMemberSpec("Sprite", "pygame.sprite.Sprite(*groups)", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("Group", "pygame.sprite.Group(*sprites)", CompletionSuggestionKind.CLASS)
        ),
        "pygame.transform" to listOf(
            CompletionMemberSpec("rotozoom", "pygame.transform.rotozoom(surface, angle, scale) -> Surface"),
            CompletionMemberSpec("rotate", "pygame.transform.rotate(surface, angle) -> Surface"),
            CompletionMemberSpec("scale", "pygame.transform.scale(surface, size) -> Surface"),
            CompletionMemberSpec("flip", "pygame.transform.flip(surface, flip_x, flip_y) -> Surface")
        ),
        "pygame.font" to listOf(
            CompletionMemberSpec("Font", "pygame.font.Font(filename, size)", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("SysFont", "pygame.font.SysFont(name, size) -> Font")
        ),
        "pygame.mouse" to listOf(
            CompletionMemberSpec("get_pos", "pygame.mouse.get_pos() -> (x, y)"),
            CompletionMemberSpec("get_pressed", "pygame.mouse.get_pressed() -> (left, middle, right)")
        ),
        "pygame.event" to listOf(
            CompletionMemberSpec("get", "pygame.event.get() -> list[Event]")
        ),
        "pygame.time" to listOf(
            CompletionMemberSpec("Clock", "pygame.time.Clock()", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("wait", "pygame.time.wait(milliseconds)"),
            CompletionMemberSpec("get_ticks", "pygame.time.get_ticks() -> int")
        ),
        "pygame.image" to listOf(
            CompletionMemberSpec("load", "pygame.image.load(filename) -> Surface"),
            CompletionMemberSpec("save", "pygame.image.save(surface, filename)")
        ),
        "PIL" to listOf(
            CompletionMemberSpec("Image", "PIL.Image module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("ImageDraw", "PIL.ImageDraw module", CompletionSuggestionKind.MODULE, "", "")
        ),
        "PIL.Image" to listOf(
            CompletionMemberSpec("new", "Image.new(mode, size, color=0) -> Image"),
            CompletionMemberSpec("open", "Image.open(fp) -> Image")
        ),
        "PIL.ImageDraw" to listOf(
            CompletionMemberSpec("Draw", "ImageDraw.Draw(im) -> ImageDraw")
        ),
        "matplotlib" to listOf(
            CompletionMemberSpec("pyplot", "matplotlib.pyplot module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("style", "matplotlib.style module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("rcParams", "matplotlib.rcParams configuration dict", CompletionSuggestionKind.FIELD, "", "")
        ),
        "matplotlib.style" to listOf(
            CompletionMemberSpec("use", "style.use(style_name)"),
            CompletionMemberSpec("available", "style.available -> list[str]", CompletionSuggestionKind.FIELD, "", "")
        ),
        "matplotlib.pyplot" to listOf(
            CompletionMemberSpec("plot", "plt.plot(*args, color=..., label=...)"),
            CompletionMemberSpec("scatter", "plt.scatter(x, y, s=..., c=...)"),
            CompletionMemberSpec("bar", "plt.bar(x, height, width=0.8)"),
            CompletionMemberSpec("barh", "plt.barh(y, width, height=0.8)"),
            CompletionMemberSpec("hist", "plt.hist(x, bins=10)"),
            CompletionMemberSpec("pie", "plt.pie(x, labels=None, autopct=None)"),
            CompletionMemberSpec("subplot", "plt.subplot(nrows, ncols, index)"),
            CompletionMemberSpec("subplots", "plt.subplots(nrows=1, ncols=1) -> (fig, ax)"),
            CompletionMemberSpec("figure", "plt.figure(figsize=(8, 6), dpi=100)"),
            CompletionMemberSpec("title", "plt.title(label)"),
            CompletionMemberSpec("suptitle", "plt.suptitle(t)"),
            CompletionMemberSpec("xlabel", "plt.xlabel(label)"),
            CompletionMemberSpec("ylabel", "plt.ylabel(label)"),
            CompletionMemberSpec("grid", "plt.grid(visible=True)"),
            CompletionMemberSpec("legend", "plt.legend()"),
            CompletionMemberSpec("style", "plt.style.use(style_name)", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("rcParams", "plt.rcParams.update({...})", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("tight_layout", "plt.tight_layout()"),
            CompletionMemberSpec("savefig", "plt.savefig(fname)"),
            CompletionMemberSpec("show", "plt.show()"),
            CompletionMemberSpec("close", "plt.close(fig=None)")
        ),
        "hashlib" to listOf(
            CompletionMemberSpec("sha256", "hashlib.sha256(data=b'')"),
            CompletionMemberSpec("md5", "hashlib.md5(data=b'')"),
            CompletionMemberSpec("sha1", "hashlib.sha1(data=b'')"),
            CompletionMemberSpec("sha512", "hashlib.sha512(data=b'')")
        ),
        "base64" to listOf(
            CompletionMemberSpec("b64encode", "base64.b64encode(s) -> bytes"),
            CompletionMemberSpec("b64decode", "base64.b64decode(s) -> bytes"),
            CompletionMemberSpec("urlsafe_b64encode", "base64.urlsafe_b64encode(s) -> bytes"),
            CompletionMemberSpec("urlsafe_b64decode", "base64.urlsafe_b64decode(s) -> bytes")
        ),
        "csv" to listOf(
            CompletionMemberSpec("reader", "csv.reader(csvfile)"),
            CompletionMemberSpec("writer", "csv.writer(csvfile)"),
            CompletionMemberSpec("DictReader", "csv.DictReader(f)"),
            CompletionMemberSpec("DictWriter", "csv.DictWriter(f, fieldnames)")
        ),
        "io" to listOf(
            CompletionMemberSpec("StringIO", "io.StringIO(initial_value='')", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("BytesIO", "io.BytesIO(initial_bytes=b'')", CompletionSuggestionKind.CLASS)
        ),
        "heapq" to listOf(
            CompletionMemberSpec("heapify", "heapq.heapify(x)"),
            CompletionMemberSpec("heappush", "heapq.heappush(heap, item)"),
            CompletionMemberSpec("heappop", "heapq.heappop(heap)"),
            CompletionMemberSpec("nlargest", "heapq.nlargest(n, iterable)"),
            CompletionMemberSpec("nsmallest", "heapq.nsmallest(n, iterable)")
        ),
        "bisect" to listOf(
            CompletionMemberSpec("bisect_left", "bisect.bisect_left(a, x) -> int"),
            CompletionMemberSpec("bisect_right", "bisect.bisect_right(a, x) -> int"),
            CompletionMemberSpec("insort", "bisect.insort(a, x)")
        ),
        "statistics" to listOf(
            CompletionMemberSpec("mean", "statistics.mean(data) -> float"),
            CompletionMemberSpec("median", "statistics.median(data)"),
            CompletionMemberSpec("mode", "statistics.mode(data)"),
            CompletionMemberSpec("stdev", "statistics.stdev(data) -> float"),
            CompletionMemberSpec("variance", "statistics.variance(data) -> float")
        ),
        "asyncio" to listOf(
            CompletionMemberSpec("run", "asyncio.run(coro)"),
            CompletionMemberSpec("sleep", "asyncio.sleep(delay)"),
            CompletionMemberSpec("gather", "asyncio.gather(*aws)"),
            CompletionMemberSpec("create_task", "asyncio.create_task(coro)")
        ),
        "uuid" to listOf(
            CompletionMemberSpec("uuid4", "uuid.uuid4() -> UUID"),
            CompletionMemberSpec("uuid5", "uuid.uuid5(namespace, name) -> UUID")
        ),
        "yaml" to listOf(
            CompletionMemberSpec("safe_load", "yaml.safe_load(stream)"),
            CompletionMemberSpec("dump", "yaml.dump(data) -> str")
        ),
        "requests" to listOf(
            CompletionMemberSpec("get", "requests.get(url, params=None, headers=None)"),
            CompletionMemberSpec("post", "requests.post(url, data=None, json=None)"),
            CompletionMemberSpec("put", "requests.put(url, data=None, json=None)"),
            CompletionMemberSpec("delete", "requests.delete(url)")
        ),
        "urllib" to listOf(
            CompletionMemberSpec("parse", "urllib.parse module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("request", "urllib.request module", CompletionSuggestionKind.MODULE, "", "")
        ),
        "urllib.parse" to listOf(
            CompletionMemberSpec("urlencode", "urllib.parse.urlencode(query) -> str"),
            CompletionMemberSpec("quote", "urllib.parse.quote(string) -> str"),
            CompletionMemberSpec("urlparse", "urllib.parse.urlparse(urlstring)")
        )
    )

    val CODE_SNIPPETS: List<SnippetSpec> = listOf(
        SnippetSpec(
            trigger = "def",
            title = "def function",
            summary = "Function definition with type hints & docstring",
            code = "def func_name(param: str) -> None:\n    \"\"\"Describe function.\"\"\"\n    pass"
        ),
        SnippetSpec(
            trigger = "class",
            title = "class blueprint",
            summary = "Class with __init__ constructor",
            code = "class MyClass:\n    def __init__(self, name: str):\n        self.name = name"
        ),
        SnippetSpec(
            trigger = "dataclass",
            title = "@dataclass model",
            summary = "Typed dataclass template",
            code = "@dataclass\nclass Item:\n    name: str\n    count: int = 0"
        ),
        SnippetSpec(
            trigger = "ifmain",
            title = "if __name__ == '__main__'",
            summary = "Script entrypoint guard",
            code = "if __name__ == \"__main__\":\n    main()"
        ),
        SnippetSpec(
            trigger = "try",
            title = "try / except / finally",
            summary = "Exception handling block",
            code = "try:\n    pass\nexcept Exception as err:\n    print(f\"Error: {err}\")"
        ),
        SnippetSpec(
            trigger = "match",
            title = "match / case",
            summary = "Structural pattern matching (Python 3.10+)",
            code = "match value:\n    case [x, y]:\n        print(x, y)\n    case _:\n        print(\"other\")"
        ),
        SnippetSpec(
            trigger = "with",
            title = "with open(...) context",
            summary = "Safe file reading/writing",
            code = "with open(\"data.txt\", \"r\") as f:\n    content = f.read()"
        )
    )

    val AUTO_IMPORTABLE_SYMBOLS: Map<String, String> = mapOf(
        "Path" to "pathlib",
        "Counter" to "collections",
        "defaultdict" to "collections",
        "deque" to "collections",
        "namedtuple" to "collections",
        "OrderedDict" to "collections",
        "datetime" to "datetime",
        "date" to "datetime",
        "timedelta" to "datetime",
        "timezone" to "datetime",
        "dataclass" to "dataclasses",
        "field" to "dataclasses",
        "asdict" to "dataclasses",
        "astuple" to "dataclasses",
        "sleep" to "time",
        "perf_counter" to "time",
        "choice" to "random",
        "randint" to "random",
        "shuffle" to "random",
        "sample" to "random",
        "sqrt" to "math",
        "ceil" to "math",
        "floor" to "math",
        "sin" to "math",
        "cos" to "math",
        "pi" to "math",
        "sha256" to "hashlib",
        "md5" to "hashlib",
        "uuid4" to "uuid",
        "StringIO" to "io",
        "BytesIO" to "io",
        "Enum" to "enum",
        "auto" to "enum",
        "reduce" to "functools",
        "lru_cache" to "functools",
        "partial" to "functools",
        "wraps" to "functools",
        "product" to "itertools",
        "combinations" to "itertools",
        "permutations" to "itertools",
        "chain" to "itertools",
        "Any" to "typing",
        "Optional" to "typing",
        "Union" to "typing",
        "List" to "typing",
        "Dict" to "typing",
        "Set" to "typing",
        "Tuple" to "typing",
        "Callable" to "typing"
    )
}
