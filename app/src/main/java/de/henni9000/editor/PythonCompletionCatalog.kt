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
        "False", "None", "True", "_", "and", "as", "assert", "async", "await",
        "break", "case", "class", "continue", "def", "del", "elif", "else", "except",
        "finally", "for", "from", "global", "if", "import", "in", "is",
        "lambda", "match", "nonlocal", "not", "or", "pass", "raise", "return", "try",
        "type", "while", "with", "yield"
    )

    val BUILTIN_FUNCTIONS: List<CompletionMemberSpec> = listOf(
        CompletionMemberSpec("print", "print(*objects, sep=' ', end='\\n')", CompletionSuggestionKind.FUNCTION, "Print values to output", "()"),
        CompletionMemberSpec("len", "len(s) -> int", CompletionSuggestionKind.FUNCTION, "Length of sequence or mapping", "()"),
        CompletionMemberSpec("range", "range(start, stop[, step]) -> range", CompletionSuggestionKind.CLASS, "Immutable integer progression", "()"),
        CompletionMemberSpec("enumerate", "enumerate(iterable, start=0)", CompletionSuggestionKind.CLASS, "Yield (index, item) pairs", "()"),
        CompletionMemberSpec("zip", "zip(*iterables, strict=False)", CompletionSuggestionKind.CLASS, "Pair items across iterables", "()"),
        CompletionMemberSpec("sorted", "sorted(iterable, key=None, reverse=False)", CompletionSuggestionKind.FUNCTION, "Return sorted list", "()"),
        CompletionMemberSpec("reversed", "reversed(seq)", CompletionSuggestionKind.CLASS, "Reverse iterator", "()"),
        CompletionMemberSpec("sum", "sum(iterable, start=0)", CompletionSuggestionKind.FUNCTION, "Sum numeric iterable", "()"),
        CompletionMemberSpec("min", "min(iterable, *[, key, default])", CompletionSuggestionKind.FUNCTION, "Smallest item", "()"),
        CompletionMemberSpec("max", "max(iterable, *[, key, default])", CompletionSuggestionKind.FUNCTION, "Largest item", "()"),
        CompletionMemberSpec("abs", "abs(x)", CompletionSuggestionKind.FUNCTION, "Absolute value", "()"),
        CompletionMemberSpec("round", "round(number[, ndigits])", CompletionSuggestionKind.FUNCTION, "Round numeric value", "()"),
        CompletionMemberSpec("pow", "pow(base, exp[, mod])", CompletionSuggestionKind.FUNCTION, "Exponentiation", "()"),
        CompletionMemberSpec("divmod", "divmod(a, b) -> (q, r)", CompletionSuggestionKind.FUNCTION, "Quotient and remainder", "()"),
        CompletionMemberSpec("map", "map(func, *iterables)", CompletionSuggestionKind.CLASS, "Apply func lazily", "()"),
        CompletionMemberSpec("filter", "filter(func, iterable)", CompletionSuggestionKind.CLASS, "Keep matching items", "()"),
        CompletionMemberSpec("any", "any(iterable) -> bool", CompletionSuggestionKind.FUNCTION, "True if any element truthy", "()"),
        CompletionMemberSpec("all", "all(iterable) -> bool", CompletionSuggestionKind.FUNCTION, "True if all elements truthy", "()"),
        CompletionMemberSpec("isinstance", "isinstance(obj, classinfo) -> bool", CompletionSuggestionKind.FUNCTION, "Check object class", "()"),
        CompletionMemberSpec("issubclass", "issubclass(cls, classinfo) -> bool", CompletionSuggestionKind.FUNCTION, "Check subclass relation", "()"),
        CompletionMemberSpec("hasattr", "hasattr(obj, name) -> bool", CompletionSuggestionKind.FUNCTION, "Check attribute existence", "()"),
        CompletionMemberSpec("getattr", "getattr(obj, name[, default])", CompletionSuggestionKind.FUNCTION, "Read dynamic attribute", "()"),
        CompletionMemberSpec("setattr", "setattr(obj, name, value)", CompletionSuggestionKind.FUNCTION, "Write dynamic attribute", "()"),
        CompletionMemberSpec("delattr", "delattr(obj, name)", CompletionSuggestionKind.FUNCTION, "Delete named attribute", "()"),
        CompletionMemberSpec("open", "open(file, mode='r')", CompletionSuggestionKind.FUNCTION, "Open workspace or local file", "()"),
        CompletionMemberSpec("input", "input(prompt='') -> str", CompletionSuggestionKind.FUNCTION, "Read interactive terminal line", "()"),
        CompletionMemberSpec("int", "int(x=0, base=10) -> int", CompletionSuggestionKind.CLASS, "Convert to integer", "()"),
        CompletionMemberSpec("float", "float(x=0.0) -> float", CompletionSuggestionKind.CLASS, "Convert to float", "()"),
        CompletionMemberSpec("complex", "complex(real=0, imag=0) -> complex", CompletionSuggestionKind.CLASS, "Construct complex number", "()"),
        CompletionMemberSpec("str", "str(object='') -> str", CompletionSuggestionKind.CLASS, "Convert to string", "()"),
        CompletionMemberSpec("bytes", "bytes(source=b'') -> bytes", CompletionSuggestionKind.CLASS, "Immutable byte sequence", "()"),
        CompletionMemberSpec("bytearray", "bytearray(source=b'') -> bytearray", CompletionSuggestionKind.CLASS, "Mutable byte sequence", "()"),
        CompletionMemberSpec("memoryview", "memoryview(object)", CompletionSuggestionKind.CLASS, "Memory buffer view", "()"),
        CompletionMemberSpec("bool", "bool(x=False) -> bool", CompletionSuggestionKind.CLASS, "Convert to boolean", "()"),
        CompletionMemberSpec("list", "list(iterable=()) -> list", CompletionSuggestionKind.CLASS, "Construct mutable list", "()"),
        CompletionMemberSpec("dict", "dict(**kwargs) -> dict", CompletionSuggestionKind.CLASS, "Construct mapping", "()"),
        CompletionMemberSpec("set", "set(iterable=()) -> set", CompletionSuggestionKind.CLASS, "Construct unique set", "()"),
        CompletionMemberSpec("frozenset", "frozenset(iterable=()) -> frozenset", CompletionSuggestionKind.CLASS, "Construct immutable set", "()"),
        CompletionMemberSpec("tuple", "tuple(iterable=()) -> tuple", CompletionSuggestionKind.CLASS, "Construct immutable tuple", "()"),
        CompletionMemberSpec("slice", "slice(stop) / slice(start, stop[, step])", CompletionSuggestionKind.CLASS, "Slice object", "()"),
        CompletionMemberSpec("object", "object()", CompletionSuggestionKind.CLASS, "Base class of all objects", "()"),
        CompletionMemberSpec("next", "next(iterator[, default])", CompletionSuggestionKind.FUNCTION, "Advance iterator/generator", "()"),
        CompletionMemberSpec("iter", "iter(object[, sentinel])", CompletionSuggestionKind.FUNCTION, "Obtain iterator", "()"),
        CompletionMemberSpec("aiter", "aiter(async_iterable)", CompletionSuggestionKind.FUNCTION, "Obtain asynchronous iterator", "()"),
        CompletionMemberSpec("anext", "anext(async_iterator[, default])", CompletionSuggestionKind.FUNCTION, "Advance asynchronous iterator", "()"),
        CompletionMemberSpec("callable", "callable(object) -> bool", CompletionSuggestionKind.FUNCTION, "Check if callable", "()"),
        CompletionMemberSpec("repr", "repr(object) -> str", CompletionSuggestionKind.FUNCTION, "Developer string repr", "()"),
        CompletionMemberSpec("ascii", "ascii(object) -> str", CompletionSuggestionKind.FUNCTION, "ASCII-escaped repr", "()"),
        CompletionMemberSpec("format", "format(value, format_spec='') -> str", CompletionSuggestionKind.FUNCTION, "Format value via format spec", "()"),
        CompletionMemberSpec("chr", "chr(i) -> str", CompletionSuggestionKind.FUNCTION, "Unicode char from codepoint", "()"),
        CompletionMemberSpec("ord", "ord(c) -> int", CompletionSuggestionKind.FUNCTION, "Codepoint from char", "()"),
        CompletionMemberSpec("hex", "hex(x) -> str", CompletionSuggestionKind.FUNCTION, "Hexadecimal string", "()"),
        CompletionMemberSpec("bin", "bin(x) -> str", CompletionSuggestionKind.FUNCTION, "Binary string", "()"),
        CompletionMemberSpec("oct", "oct(x) -> str", CompletionSuggestionKind.FUNCTION, "Octal string", "()"),
        CompletionMemberSpec("hash", "hash(object) -> int", CompletionSuggestionKind.FUNCTION, "Hash value of object", "()"),
        CompletionMemberSpec("id", "id(object) -> int", CompletionSuggestionKind.FUNCTION, "Unique object identity", "()"),
        CompletionMemberSpec("type", "type(object)", CompletionSuggestionKind.CLASS, "Return object type or construct class", "()"),
        CompletionMemberSpec("super", "super([type[, object-or-type]])", CompletionSuggestionKind.CLASS, "Access superclass methods", "()"),
        CompletionMemberSpec("property", "property(fget=None, fset=None, fdel=None, doc=None)", CompletionSuggestionKind.CLASS, "Property attribute descriptor", "()"),
        CompletionMemberSpec("classmethod", "classmethod(function)", CompletionSuggestionKind.CLASS, "Convert function to class method", "()"),
        CompletionMemberSpec("staticmethod", "staticmethod(function)", CompletionSuggestionKind.CLASS, "Convert function to static method", "()"),
        CompletionMemberSpec("dir", "dir([object]) -> list[str]", CompletionSuggestionKind.FUNCTION, "List object attributes", "()"),
        CompletionMemberSpec("vars", "vars([object]) -> dict", CompletionSuggestionKind.FUNCTION, "Object __dict__ fields", "()"),
        CompletionMemberSpec("globals", "globals() -> dict", CompletionSuggestionKind.FUNCTION, "Current global symbol table", "()"),
        CompletionMemberSpec("locals", "locals() -> dict", CompletionSuggestionKind.FUNCTION, "Current local symbol table", "()"),
        CompletionMemberSpec("eval", "eval(expression[, globals[, locals]])", CompletionSuggestionKind.FUNCTION, "Evaluate Python expression", "()"),
        CompletionMemberSpec("exec", "exec(object[, globals[, locals]])", CompletionSuggestionKind.FUNCTION, "Execute Python code", "()"),
        CompletionMemberSpec("compile", "compile(source, filename, mode, ...)", CompletionSuggestionKind.FUNCTION, "Compile source into code object", "()"),
        CompletionMemberSpec("breakpoint", "breakpoint(*args, **kws)", CompletionSuggestionKind.FUNCTION, "Enter debugger", "()"),
        CompletionMemberSpec("help", "help([object])", CompletionSuggestionKind.FUNCTION, "Interactive help system", "()"),
        CompletionMemberSpec("exit", "exit([code])", CompletionSuggestionKind.FUNCTION, "Exit interpreter", "()"),
        CompletionMemberSpec("quit", "quit([code])", CompletionSuggestionKind.FUNCTION, "Exit interpreter", "()"),
        CompletionMemberSpec("copyright", "copyright()", CompletionSuggestionKind.FUNCTION, "Python copyright notice", "()"),
        CompletionMemberSpec("credits", "credits()", CompletionSuggestionKind.FUNCTION, "Python contributors", "()"),
        CompletionMemberSpec("license", "license()", CompletionSuggestionKind.FUNCTION, "Python license text", "()"),
        CompletionMemberSpec("Ellipsis", "Ellipsis (...)", CompletionSuggestionKind.FIELD, "Ellipsis singleton", ""),
        CompletionMemberSpec("NotImplemented", "NotImplemented", CompletionSuggestionKind.FIELD, "NotImplemented singleton", ""),
        // Built-in Exception & Warning hierarchy
        CompletionMemberSpec("BaseException", "BaseException(*args)", CompletionSuggestionKind.CLASS, "Common base class for all exceptions", "()"),
        CompletionMemberSpec("BaseExceptionGroup", "BaseExceptionGroup(message, exceptions)", CompletionSuggestionKind.CLASS, "Exception group", "()"),
        CompletionMemberSpec("Exception", "Exception(*args)", CompletionSuggestionKind.CLASS, "Base class for non-exit exceptions", "()"),
        CompletionMemberSpec("ExceptionGroup", "ExceptionGroup(message, exceptions)", CompletionSuggestionKind.CLASS, "Exception group", "()"),
        CompletionMemberSpec("ArithmeticError", "ArithmeticError(*args)", CompletionSuggestionKind.CLASS, "Base class for arithmetic errors", "()"),
        CompletionMemberSpec("AssertionError", "AssertionError(*args)", CompletionSuggestionKind.CLASS, "assert statement failed", "()"),
        CompletionMemberSpec("AttributeError", "AttributeError(*args)", CompletionSuggestionKind.CLASS, "Attribute not found", "()"),
        CompletionMemberSpec("BlockingIOError", "BlockingIOError(*args)", CompletionSuggestionKind.CLASS, "I/O would block", "()"),
        CompletionMemberSpec("BrokenPipeError", "BrokenPipeError(*args)", CompletionSuggestionKind.CLASS, "Broken pipe error", "()"),
        CompletionMemberSpec("BufferError", "BufferError(*args)", CompletionSuggestionKind.CLASS, "Buffer-related error", "()"),
        CompletionMemberSpec("ChildProcessError", "ChildProcessError(*args)", CompletionSuggestionKind.CLASS, "Child process operation failed", "()"),
        CompletionMemberSpec("ConnectionAbortedError", "ConnectionAbortedError(*args)", CompletionSuggestionKind.CLASS, "Connection aborted", "()"),
        CompletionMemberSpec("ConnectionError", "ConnectionError(*args)", CompletionSuggestionKind.CLASS, "Base class for connection errors", "()"),
        CompletionMemberSpec("ConnectionRefusedError", "ConnectionRefusedError(*args)", CompletionSuggestionKind.CLASS, "Connection refused", "()"),
        CompletionMemberSpec("ConnectionResetError", "ConnectionResetError(*args)", CompletionSuggestionKind.CLASS, "Connection reset by peer", "()"),
        CompletionMemberSpec("EOFError", "EOFError(*args)", CompletionSuggestionKind.CLASS, "End-of-file condition", "()"),
        CompletionMemberSpec("EnvironmentError", "EnvironmentError(*args)", CompletionSuggestionKind.CLASS, "Alias of OSError", "()"),
        CompletionMemberSpec("FileExistsError", "FileExistsError(*args)", CompletionSuggestionKind.CLASS, "File or directory already exists", "()"),
        CompletionMemberSpec("FileNotFoundError", "FileNotFoundError(*args)", CompletionSuggestionKind.CLASS, "File or directory not found", "()"),
        CompletionMemberSpec("FloatingPointError", "FloatingPointError(*args)", CompletionSuggestionKind.CLASS, "Floating point operation failed", "()"),
        CompletionMemberSpec("GeneratorExit", "GeneratorExit()", CompletionSuggestionKind.CLASS, "Generator or coroutine closed", "()"),
        CompletionMemberSpec("IOError", "IOError(*args)", CompletionSuggestionKind.CLASS, "Alias of OSError", "()"),
        CompletionMemberSpec("ImportError", "ImportError(*args)", CompletionSuggestionKind.CLASS, "Import failed", "()"),
        CompletionMemberSpec("IndentationError", "IndentationError(*args)", CompletionSuggestionKind.CLASS, "Improper indentation", "()"),
        CompletionMemberSpec("IndexError", "IndexError(*args)", CompletionSuggestionKind.CLASS, "Sequence subscript out of range", "()"),
        CompletionMemberSpec("InterruptedError", "InterruptedError(*args)", CompletionSuggestionKind.CLASS, "System call interrupted", "()"),
        CompletionMemberSpec("IsADirectoryError", "IsADirectoryError(*args)", CompletionSuggestionKind.CLASS, "Path is a directory", "()"),
        CompletionMemberSpec("KeyError", "KeyError(*args)", CompletionSuggestionKind.CLASS, "Mapping key not found", "()"),
        CompletionMemberSpec("KeyboardInterrupt", "KeyboardInterrupt(*args)", CompletionSuggestionKind.CLASS, "Program interrupted by user", "()"),
        CompletionMemberSpec("LookupError", "LookupError(*args)", CompletionSuggestionKind.CLASS, "Base class for lookup errors", "()"),
        CompletionMemberSpec("MemoryError", "MemoryError(*args)", CompletionSuggestionKind.CLASS, "Out of memory", "()"),
        CompletionMemberSpec("ModuleNotFoundError", "ModuleNotFoundError(*args)", CompletionSuggestionKind.CLASS, "Module could not be found", "()"),
        CompletionMemberSpec("NameError", "NameError(*args)", CompletionSuggestionKind.CLASS, "Name not found in scope", "()"),
        CompletionMemberSpec("NotADirectoryError", "NotADirectoryError(*args)", CompletionSuggestionKind.CLASS, "Not a directory", "()"),
        CompletionMemberSpec("NotImplementedError", "NotImplementedError(*args)", CompletionSuggestionKind.CLASS, "Method or function not implemented", "()"),
        CompletionMemberSpec("OSError", "OSError(*args)", CompletionSuggestionKind.CLASS, "Operating system error", "()"),
        CompletionMemberSpec("OverflowError", "OverflowError(*args)", CompletionSuggestionKind.CLASS, "Result too large to represent", "()"),
        CompletionMemberSpec("PermissionError", "PermissionError(*args)", CompletionSuggestionKind.CLASS, "Insufficient permissions", "()"),
        CompletionMemberSpec("ProcessLookupError", "ProcessLookupError(*args)", CompletionSuggestionKind.CLASS, "Process not found", "()"),
        CompletionMemberSpec("PythonFinalizationError", "PythonFinalizationError(*args)", CompletionSuggestionKind.CLASS, "Operation blocked during interpreter finalization", "()"),
        CompletionMemberSpec("RecursionError", "RecursionError(*args)", CompletionSuggestionKind.CLASS, "Maximum recursion depth exceeded", "()"),
        CompletionMemberSpec("ReferenceError", "ReferenceError(*args)", CompletionSuggestionKind.CLASS, "Weak reference proxy error", "()"),
        CompletionMemberSpec("RuntimeError", "RuntimeError(*args)", CompletionSuggestionKind.CLASS, "Unspecified run-time error", "()"),
        CompletionMemberSpec("StopAsyncIteration", "StopAsyncIteration()", CompletionSuggestionKind.CLASS, "Signal end of async iterator", "()"),
        CompletionMemberSpec("StopIteration", "StopIteration(value=None)", CompletionSuggestionKind.CLASS, "Signal end of iterator", "()"),
        CompletionMemberSpec("SyntaxError", "SyntaxError(*args)", CompletionSuggestionKind.CLASS, "Invalid Python syntax", "()"),
        CompletionMemberSpec("SystemError", "SystemError(*args)", CompletionSuggestionKind.CLASS, "Internal interpreter error", "()"),
        CompletionMemberSpec("SystemExit", "SystemExit(code=0)", CompletionSuggestionKind.CLASS, "Request interpreter exit", "()"),
        CompletionMemberSpec("TabError", "TabError(*args)", CompletionSuggestionKind.CLASS, "Inconsistent use of tabs and spaces", "()"),
        CompletionMemberSpec("TimeoutError", "TimeoutError(*args)", CompletionSuggestionKind.CLASS, "Timed out", "()"),
        CompletionMemberSpec("TypeError", "TypeError(*args)", CompletionSuggestionKind.CLASS, "Inappropriate argument type", "()"),
        CompletionMemberSpec("UnboundLocalError", "UnboundLocalError(*args)", CompletionSuggestionKind.CLASS, "Local variable referenced before assignment", "()"),
        CompletionMemberSpec("UnicodeDecodeError", "UnicodeDecodeError(*args)", CompletionSuggestionKind.CLASS, "Unicode decoding error", "()"),
        CompletionMemberSpec("UnicodeEncodeError", "UnicodeEncodeError(*args)", CompletionSuggestionKind.CLASS, "Unicode encoding error", "()"),
        CompletionMemberSpec("UnicodeError", "UnicodeError(*args)", CompletionSuggestionKind.CLASS, "Unicode encoding/decoding error", "()"),
        CompletionMemberSpec("UnicodeTranslateError", "UnicodeTranslateError(*args)", CompletionSuggestionKind.CLASS, "Unicode translation error", "()"),
        CompletionMemberSpec("ValueError", "ValueError(*args)", CompletionSuggestionKind.CLASS, "Inappropriate argument value", "()"),
        CompletionMemberSpec("ZeroDivisionError", "ZeroDivisionError(*args)", CompletionSuggestionKind.CLASS, "Division or modulo by zero", "()"),
        CompletionMemberSpec("Warning", "Warning(*args)", CompletionSuggestionKind.CLASS, "Base class for warnings", "()"),
        CompletionMemberSpec("BytesWarning", "BytesWarning(*args)", CompletionSuggestionKind.CLASS, "Bytes-related warning", "()"),
        CompletionMemberSpec("DeprecationWarning", "DeprecationWarning(*args)", CompletionSuggestionKind.CLASS, "Deprecated feature warning", "()"),
        CompletionMemberSpec("EncodingWarning", "EncodingWarning(*args)", CompletionSuggestionKind.CLASS, "Encoding-related warning", "()"),
        CompletionMemberSpec("FutureWarning", "FutureWarning(*args)", CompletionSuggestionKind.CLASS, "Future behavior change warning", "()"),
        CompletionMemberSpec("ImportWarning", "ImportWarning(*args)", CompletionSuggestionKind.CLASS, "Import-related warning", "()"),
        CompletionMemberSpec("PendingDeprecationWarning", "PendingDeprecationWarning(*args)", CompletionSuggestionKind.CLASS, "Pending deprecation warning", "()"),
        CompletionMemberSpec("ResourceWarning", "ResourceWarning(*args)", CompletionSuggestionKind.CLASS, "Resource usage warning", "()"),
        CompletionMemberSpec("RuntimeWarning", "RuntimeWarning(*args)", CompletionSuggestionKind.CLASS, "Runtime warning", "()"),
        CompletionMemberSpec("SyntaxWarning", "SyntaxWarning(*args)", CompletionSuggestionKind.CLASS, "Dubious syntax warning", "()"),
        CompletionMemberSpec("UnicodeWarning", "UnicodeWarning(*args)", CompletionSuggestionKind.CLASS, "Unicode warning", "()"),
        CompletionMemberSpec("UserWarning", "UserWarning(*args)", CompletionSuggestionKind.CLASS, "User-generated warning", "()")
    )

    val STDLIB_MODULES: List<String> = listOf(
        "PIL", "abc", "android", "argparse", "asyncio", "base64", "bisect", "cmath", "codecs",
        "collections", "collections.abc", "contextlib", "copy", "csv", "dataclasses",
        "datetime", "decimal", "difflib", "email", "email.utils", "enum", "errno",
        "fnmatch", "fractions", "functools", "gc", "glob", "gzip", "hashlib", "heapq",
        "hmac", "html", "html.parser", "http", "http.client", "importlib", "importlib.metadata",
        "importlib.util", "inspect", "io", "ipaddress", "itertools", "json", "keyword",
        "linecache", "locale", "logging", "math", "matplotlib", "matplotlib.pyplot", "mimetypes",
        "numbers", "numpy", "numpy.linalg", "numpy.random", "operator", "os", "os.path", "pandas", "pathlib",
        "pickle", "platform", "pprint", "pygame", "pygame.display", "pygame.draw", "pygame.event",
        "pygame.font", "pygame.gfxdraw", "pygame.image", "pygame.math", "pygame.mouse",
        "pygame.sprite", "pygame.time", "pygame.transform", "queue", "random", "re", "requests",
        "scipy", "secrets", "shutil", "socket", "sqlite3", "statistics", "string", "struct",
        "subprocess", "sys", "tempfile", "textwrap", "threading", "time", "traceback", "types",
        "typing", "unicodedata", "unittest", "urllib", "urllib.parse", "uuid", "warnings",
        "weakref", "xml", "xml.etree", "xml.etree.ElementTree", "yaml", "zipfile", "zlib"
    )

    val TYPE_MEMBERS: Map<String, List<CompletionMemberSpec>> = mapOf(
        "str" to listOf(
            CompletionMemberSpec("capitalize", "str.capitalize() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("casefold", "str.casefold() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("center", "str.center(width[, fillchar]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("count", "str.count(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("encode", "str.encode(encoding='utf-8', errors='strict') -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("endswith", "str.endswith(suffix[, start[, end]]) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("expandtabs", "str.expandtabs(tabsize=8) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("find", "str.find(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("format", "str.format(*args, **kwargs) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("format_map", "str.format_map(mapping) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "str.index(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalnum", "str.isalnum() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalpha", "str.isalpha() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isascii", "str.isascii() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isdecimal", "str.isdecimal() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isdigit", "str.isdigit() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isidentifier", "str.isidentifier() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("islower", "str.islower() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isnumeric", "str.isnumeric() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isprintable", "str.isprintable() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isspace", "str.isspace() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("istitle", "str.istitle() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isupper", "str.isupper() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("join", "str.join(iterable) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("ljust", "str.ljust(width[, fillchar]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lower", "str.lower() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lstrip", "str.lstrip([chars]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("maketrans", "str.maketrans(x[, y[, z]]) -> dict", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("partition", "str.partition(sep) -> (head, sep, tail)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("removeprefix", "str.removeprefix(prefix) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("removesuffix", "str.removesuffix(suffix) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("replace", "str.replace(old, new[, count]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rfind", "str.rfind(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rindex", "str.rindex(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rjust", "str.rjust(width[, fillchar]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rpartition", "str.rpartition(sep) -> (head, sep, tail)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rsplit", "str.rsplit(sep=None, maxsplit=-1) -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rstrip", "str.rstrip([chars]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("split", "str.split(sep=None, maxsplit=-1) -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("splitlines", "str.splitlines(keepends=False) -> list[str]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("startswith", "str.startswith(prefix[, start[, end]]) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("strip", "str.strip([chars]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("swapcase", "str.swapcase() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("title", "str.title() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("translate", "str.translate(table) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("upper", "str.upper() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("zfill", "str.zfill(width) -> str", CompletionSuggestionKind.METHOD)
        ),
        "list" to listOf(
            CompletionMemberSpec("append", "list.append(obj)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clear", "list.clear()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "list.copy() -> list", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("count", "list.count(value) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("extend", "list.extend(iterable)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "list.index(value[, start[, stop]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("insert", "list.insert(index, obj)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pop", "list.pop(index=-1)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("remove", "list.remove(value)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("reverse", "list.reverse()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("sort", "list.sort(key=None, reverse=False)", CompletionSuggestionKind.METHOD)
        ),
        "tuple" to listOf(
            CompletionMemberSpec("count", "tuple.count(value) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "tuple.index(value[, start[, stop]]) -> int", CompletionSuggestionKind.METHOD)
        ),
        "dict" to listOf(
            CompletionMemberSpec("clear", "dict.clear()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "dict.copy() -> dict", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fromkeys", "dict.fromkeys(iterable, value=None) -> dict", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("get", "dict.get(key, default=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("items", "dict.items()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("keys", "dict.keys()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pop", "dict.pop(key[, default])", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("popitem", "dict.popitem() -> (key, value)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("setdefault", "dict.setdefault(key, default=None)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("update", "dict.update([other, ]**kwargs)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("values", "dict.values()", CompletionSuggestionKind.METHOD)
        ),
        "set" to listOf(
            CompletionMemberSpec("add", "set.add(elem)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clear", "set.clear()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "set.copy() -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("difference", "set.difference(*others) -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("difference_update", "set.difference_update(*others)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("discard", "set.discard(elem)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("intersection", "set.intersection(*others) -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("intersection_update", "set.intersection_update(*others)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isdisjoint", "set.isdisjoint(other) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("issubset", "set.issubset(other) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("issuperset", "set.issuperset(other) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pop", "set.pop()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("remove", "set.remove(elem)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("symmetric_difference", "set.symmetric_difference(other) -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("symmetric_difference_update", "set.symmetric_difference_update(other)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("union", "set.union(*others) -> set", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("update", "set.update(*others)", CompletionSuggestionKind.METHOD)
        ),
        "frozenset" to listOf(
            CompletionMemberSpec("copy", "frozenset.copy() -> frozenset", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("difference", "frozenset.difference(*others) -> frozenset", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("intersection", "frozenset.intersection(*others) -> frozenset", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isdisjoint", "frozenset.isdisjoint(other) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("issubset", "frozenset.issubset(other) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("issuperset", "frozenset.issuperset(other) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("symmetric_difference", "frozenset.symmetric_difference(other) -> frozenset", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("union", "frozenset.union(*others) -> frozenset", CompletionSuggestionKind.METHOD)
        ),
        "int" to listOf(
            CompletionMemberSpec("as_integer_ratio", "int.as_integer_ratio() -> (int, int)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("bit_count", "int.bit_count() -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("bit_length", "int.bit_length() -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("conjugate", "int.conjugate() -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("denominator", "int.denominator -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("from_bytes", "int.from_bytes(bytes, byteorder='big', *, signed=False) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("imag", "int.imag -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("is_integer", "int.is_integer() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("numerator", "int.numerator -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("real", "int.real -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("to_bytes", "int.to_bytes(length=1, byteorder='big', *, signed=False) -> bytes", CompletionSuggestionKind.METHOD)
        ),
        "float" to listOf(
            CompletionMemberSpec("as_integer_ratio", "float.as_integer_ratio() -> (int, int)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("conjugate", "float.conjugate() -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fromhex", "float.fromhex(string) -> float", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("hex", "float.hex() -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("imag", "float.imag -> float", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("is_integer", "float.is_integer() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("real", "float.real -> float", CompletionSuggestionKind.FIELD, "", "")
        ),
        "complex" to listOf(
            CompletionMemberSpec("conjugate", "complex.conjugate() -> complex", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("imag", "complex.imag -> float", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("real", "complex.real -> float", CompletionSuggestionKind.FIELD, "", "")
        ),
        "range" to listOf(
            CompletionMemberSpec("start", "range.start -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("stop", "range.stop -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("step", "range.step -> int", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("count", "range.count(value) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "range.index(value) -> int", CompletionSuggestionKind.METHOD)
        ),
        "slice" to listOf(
            CompletionMemberSpec("start", "slice.start", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("stop", "slice.stop", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("step", "slice.step", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("indices", "slice.indices(length) -> (start, stop, stride)", CompletionSuggestionKind.METHOD)
        ),
        "BaseException" to listOf(
            CompletionMemberSpec("args", "BaseException.args -> tuple", CompletionSuggestionKind.FIELD, "", ""),
            CompletionMemberSpec("with_traceback", "BaseException.with_traceback(tb)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("add_note", "BaseException.add_note(note)", CompletionSuggestionKind.METHOD)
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
            CompletionMemberSpec("capitalize", "bytes.capitalize() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("center", "bytes.center(width[, fillbyte]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("count", "bytes.count(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("decode", "bytes.decode(encoding='utf-8', errors='strict') -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("endswith", "bytes.endswith(suffix[, start[, end]]) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("expandtabs", "bytes.expandtabs(tabsize=8) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("find", "bytes.find(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fromhex", "bytes.fromhex(string) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("hex", "bytes.hex([sep[, bytes_per_sep]]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "bytes.index(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalnum", "bytes.isalnum() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalpha", "bytes.isalpha() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isascii", "bytes.isascii() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isdigit", "bytes.isdigit() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("islower", "bytes.islower() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isspace", "bytes.isspace() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("istitle", "bytes.istitle() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isupper", "bytes.isupper() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("join", "bytes.join(iterable) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("ljust", "bytes.ljust(width[, fillbyte]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lower", "bytes.lower() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lstrip", "bytes.lstrip([chars]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("maketrans", "bytes.maketrans(frm, to) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("partition", "bytes.partition(sep) -> (head, sep, tail)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("removeprefix", "bytes.removeprefix(prefix) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("removesuffix", "bytes.removesuffix(suffix) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("replace", "bytes.replace(old, new[, count]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rfind", "bytes.rfind(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rindex", "bytes.rindex(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rjust", "bytes.rjust(width[, fillbyte]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rpartition", "bytes.rpartition(sep) -> (head, sep, tail)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rsplit", "bytes.rsplit(sep=None, maxsplit=-1) -> list[bytes]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rstrip", "bytes.rstrip([chars]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("split", "bytes.split(sep=None, maxsplit=-1) -> list[bytes]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("splitlines", "bytes.splitlines(keepends=False) -> list[bytes]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("startswith", "bytes.startswith(prefix[, start[, end]]) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("strip", "bytes.strip([chars]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("swapcase", "bytes.swapcase() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("title", "bytes.title() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("translate", "bytes.translate(table[, delete]) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("upper", "bytes.upper() -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("zfill", "bytes.zfill(width) -> bytes", CompletionSuggestionKind.METHOD)
        ),
        "bytearray" to listOf(
            CompletionMemberSpec("append", "bytearray.append(item)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("capitalize", "bytearray.capitalize() -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("center", "bytearray.center(width[, fillbyte]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("clear", "bytearray.clear()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("copy", "bytearray.copy() -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("count", "bytearray.count(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("decode", "bytearray.decode(encoding='utf-8', errors='strict') -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("endswith", "bytearray.endswith(suffix[, start[, end]]) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("expandtabs", "bytearray.expandtabs(tabsize=8) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("extend", "bytearray.extend(iterable)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("find", "bytearray.find(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("fromhex", "bytearray.fromhex(string) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("hex", "bytearray.hex([sep[, bytes_per_sep]]) -> str", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("index", "bytearray.index(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("insert", "bytearray.insert(index, item)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalnum", "bytearray.isalnum() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isalpha", "bytearray.isalpha() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isascii", "bytearray.isascii() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isdigit", "bytearray.isdigit() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("islower", "bytearray.islower() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isspace", "bytearray.isspace() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("istitle", "bytearray.istitle() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("isupper", "bytearray.isupper() -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("join", "bytearray.join(iterable) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("ljust", "bytearray.ljust(width[, fillbyte]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lower", "bytearray.lower() -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("lstrip", "bytearray.lstrip([chars]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("maketrans", "bytearray.maketrans(frm, to) -> bytes", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("partition", "bytearray.partition(sep) -> (head, sep, tail)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("pop", "bytearray.pop(index=-1) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("remove", "bytearray.remove(value)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("removeprefix", "bytearray.removeprefix(prefix) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("removesuffix", "bytearray.removesuffix(suffix) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("replace", "bytearray.replace(old, new[, count]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("reverse", "bytearray.reverse()", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rfind", "bytearray.rfind(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rindex", "bytearray.rindex(sub[, start[, end]]) -> int", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rjust", "bytearray.rjust(width[, fillbyte]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rpartition", "bytearray.rpartition(sep) -> (head, sep, tail)", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rsplit", "bytearray.rsplit(sep=None, maxsplit=-1) -> list[bytearray]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("rstrip", "bytearray.rstrip([chars]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("split", "bytearray.split(sep=None, maxsplit=-1) -> list[bytearray]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("splitlines", "bytearray.splitlines(keepends=False) -> list[bytearray]", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("startswith", "bytearray.startswith(prefix[, start[, end]]) -> bool", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("strip", "bytearray.strip([chars]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("swapcase", "bytearray.swapcase() -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("title", "bytearray.title() -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("translate", "bytearray.translate(table[, delete]) -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("upper", "bytearray.upper() -> bytearray", CompletionSuggestionKind.METHOD),
            CompletionMemberSpec("zfill", "bytearray.zfill(width) -> bytearray", CompletionSuggestionKind.METHOD)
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
            CompletionMemberSpec("unquote", "urllib.parse.unquote(string) -> str"),
            CompletionMemberSpec("urlparse", "urllib.parse.urlparse(urlstring)")
        ),
        "pandas" to listOf(
            CompletionMemberSpec("DataFrame", "pandas.DataFrame(data=None, index=None, columns=None)", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("Series", "pandas.Series(data=None, index=None)", CompletionSuggestionKind.CLASS),
            CompletionMemberSpec("read_csv", "pandas.read_csv(filepath_or_buffer, ...) -> DataFrame"),
            CompletionMemberSpec("read_json", "pandas.read_json(path_or_buf, ...) -> DataFrame"),
            CompletionMemberSpec("concat", "pandas.concat(objs, axis=0) -> DataFrame"),
            CompletionMemberSpec("merge", "pandas.merge(left, right, how='inner', on=None) -> DataFrame"),
            CompletionMemberSpec("to_numeric", "pandas.to_numeric(arg, errors='raise')"),
            CompletionMemberSpec("date_range", "pandas.date_range(start=None, end=None, periods=None)"),
            CompletionMemberSpec("isna", "pandas.isna(obj)"),
            CompletionMemberSpec("notna", "pandas.notna(obj)")
        ),
        "scipy" to listOf(
            CompletionMemberSpec("stats", "scipy.stats module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("optimize", "scipy.optimize module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("integrate", "scipy.integrate module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("interpolate", "scipy.interpolate module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("linalg", "scipy.linalg module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("fft", "scipy.fft module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("signal", "scipy.signal module", CompletionSuggestionKind.MODULE, "", ""),
            CompletionMemberSpec("sparse", "scipy.sparse module", CompletionSuggestionKind.MODULE, "", "")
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
