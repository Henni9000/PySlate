package de.henni9000.runtime

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue

object PythonExtraModules {

    fun createModule(name: String, workspaceDir: File?, interp: PythonInterpreter): PyModule? {
        val lower = name.lowercase()
        val direct = when (lower) {
            "collections.abc" -> createCollectionsAbcModule()
            "warnings" -> createWarningsModule()
            "types" -> createTypesModule()
            "operator" -> createOperatorModule(interp)
            "inspect" -> createInspectModule(interp)
            "importlib" -> createImportlibModule(workspaceDir, interp)
            "importlib.metadata" -> createImportlibMetadataModule(interp)
            "importlib.util" -> createImportlibUtilModule(workspaceDir, interp)
            "weakref" -> createWeakrefModule()
            "platform" -> createPlatformModule()
            "errno" -> createErrnoModule()
            "threading" -> createThreadingModule()
            "queue" -> createQueueModule()
            "traceback" -> createTracebackModule()
            "tempfile" -> createTempfileModule(workspaceDir, interp.sandboxedExtensionMode)
            "gc" -> createGcModule()
            else -> null
        }
        return direct ?: PythonExtraModules2.createModule(name, workspaceDir, interp)
    }

    private fun createCollectionsAbcModule(): PyModule {
        val abcNames = listOf(
            "Iterable", "Iterator", "Callable", "Container", "Sequence", "MutableSequence",
            "Mapping", "MutableMapping", "Set", "MutableSet", "Hashable", "Sized",
            "Collection", "ByteString", "MappingView", "ItemsView", "KeysView", "ValuesView"
        )
        val members = linkedMapOf<String, Any?>("__name__" to "collections.abc")
        for (n in abcNames) {
            members[n] = PyClass(n, emptyList(), linkedMapOf())
        }
        return PyModule("collections.abc", members)
    }

    private fun createWarningsModule(): PyModule {
        val warningCls = PyClass("Warning", emptyList(), linkedMapOf())
        val userWarningCls = PyClass("UserWarning", listOf(warningCls), linkedMapOf())
        val deprecationWarningCls = PyClass("DeprecationWarning", listOf(warningCls), linkedMapOf())
        return PyModule("warnings", linkedMapOf(
            "Warning" to warningCls,
            "UserWarning" to userWarningCls,
            "DeprecationWarning" to deprecationWarningCls,
            "warn" to PyBuiltin("warn") { _, _ -> null },
            "filterwarnings" to PyBuiltin("filterwarnings") { _, _ -> null },
            "simplefilter" to PyBuiltin("simplefilter") { _, _ -> null }
        ))
    }

    private fun createTypesModule(): PyModule {
        val snCls = PyClass("SimpleNamespace", emptyList(), linkedMapOf())
        snCls.members["__call_override__"] = PyBuiltin("SimpleNamespace") { _, kwargs ->
            val fields = linkedMapOf<String, Any?>()
            fields.putAll(kwargs)
            PyInstance(snCls, fields)
        }
        return PyModule("types", linkedMapOf(
            "SimpleNamespace" to snCls,
            "ModuleType" to PyClass("ModuleType", emptyList(), linkedMapOf()),
            "MethodType" to PyClass("MethodType", emptyList(), linkedMapOf()),
            "FunctionType" to PyClass("FunctionType", emptyList(), linkedMapOf()),
            "MappingProxyType" to PyClass("MappingProxyType", emptyList(), linkedMapOf()),
            "GenericAlias" to PyClass("GenericAlias", emptyList(), linkedMapOf()),
            "UnionType" to PyClass("UnionType", emptyList(), linkedMapOf())
        ))
    }

    private fun createOperatorModule(interp: PythonInterpreter): PyModule {
        fun isIntLike(v: Any?): Boolean = v is Long || v is Int || v is Boolean
        fun asLong(v: Any?): Long = if (v is Boolean) (if (v) 1L else 0L) else PythonStdlib.toLong(v)
        return PyModule("operator", linkedMapOf(
            "add" to PyBuiltin("add") { args, _ ->
                val a = args[0]; val b = args[1]
                when {
                    a is String && b is String -> a + b
                    a is PyTuple && b is PyTuple -> PyTuple(a.items + b.items)
                    a is List<*> && b is List<*> -> (a + b).toMutableList()
                    a is PyBytes && b is PyBytes -> PyBytes(a.bytes + b.bytes)
                    isIntLike(a) && isIntLike(b) -> asLong(a) + asLong(b)
                    else -> PythonStdlib.toDouble(a) + PythonStdlib.toDouble(b)
                }
            },
            "sub" to PyBuiltin("sub") { args, _ ->
                val a = args[0]; val b = args[1]
                if (isIntLike(a) && isIntLike(b)) asLong(a) - asLong(b)
                else PythonStdlib.toDouble(a) - PythonStdlib.toDouble(b)
            },
            "mul" to PyBuiltin("mul") { args, _ ->
                val a = args[0]; val b = args[1]
                when {
                    a is String && isIntLike(b) -> a.repeat(asLong(b).toInt().coerceAtLeast(0))
                    isIntLike(a) && b is String -> b.repeat(asLong(a).toInt().coerceAtLeast(0))
                    a is PyTuple && isIntLike(b) -> {
                        val n = asLong(b).toInt().coerceAtLeast(0)
                        PyTuple(List(n) { a.items }.flatten())
                    }
                    isIntLike(a) && b is PyTuple -> {
                        val n = asLong(a).toInt().coerceAtLeast(0)
                        PyTuple(List(n) { b.items }.flatten())
                    }
                    a is List<*> && isIntLike(b) -> {
                        val n = asLong(b).toInt().coerceAtLeast(0)
                        List(n) { a }.flatten().toMutableList()
                    }
                    isIntLike(a) && b is List<*> -> {
                        val n = asLong(a).toInt().coerceAtLeast(0)
                        List(n) { b }.flatten().toMutableList()
                    }
                    isIntLike(a) && isIntLike(b) -> asLong(a) * asLong(b)
                    else -> PythonStdlib.toDouble(a) * PythonStdlib.toDouble(b)
                }
            },
            "truediv" to PyBuiltin("truediv") { args, _ ->
                val rhs = PythonStdlib.toDouble(args[1])
                if (rhs == 0.0) throw PyInterpreterException("ZeroDivisionError: division by zero", 0, "ZeroDivisionError")
                PythonStdlib.toDouble(args[0]) / rhs
            },
            "floordiv" to PyBuiltin("floordiv") { args, _ ->
                val a = args[0]; val b = args[1]
                if (isIntLike(a) && isIntLike(b)) {
                    val d = asLong(b)
                    if (d == 0L) throw PyInterpreterException("ZeroDivisionError: integer division or modulo by zero", 0, "ZeroDivisionError")
                    Math.floorDiv(asLong(a), d)
                } else {
                    val d = PythonStdlib.toDouble(b)
                    if (d == 0.0) throw PyInterpreterException("ZeroDivisionError: float floor division by zero", 0, "ZeroDivisionError")
                    kotlin.math.floor(PythonStdlib.toDouble(a) / d)
                }
            },
            "mod" to PyBuiltin("mod") { args, _ ->
                val a = args[0]; val b = args[1]
                if (a is String) PythonStdlib.printfFormat(a, b, 0)
                else if (isIntLike(a) && isIntLike(b)) {
                    val d = asLong(b)
                    if (d == 0L) throw PyInterpreterException("ZeroDivisionError: integer modulo by zero", 0, "ZeroDivisionError")
                    Math.floorMod(asLong(a), d)
                } else {
                    val l = PythonStdlib.toDouble(a)
                    val r = PythonStdlib.toDouble(b)
                    if (r == 0.0) throw PyInterpreterException("ZeroDivisionError: float modulo", 0, "ZeroDivisionError")
                    l - kotlin.math.floor(l / r) * r
                }
            },
            "pow" to PyBuiltin("pow") { args, _ ->
                val a = args[0]; val b = args[1]
                if (isIntLike(a) && isIntLike(b) && asLong(b) >= 0L) PythonStdlib.intPow(asLong(a), asLong(b))
                else Math.pow(PythonStdlib.toDouble(a), PythonStdlib.toDouble(b))
            },
            "eq" to PyBuiltin("eq") { args, _ -> PythonStdlib.pyEquals(args[0], args[1], interp) },
            "ne" to PyBuiltin("ne") { args, _ -> !PythonStdlib.pyEquals(args[0], args[1], interp) },
            "lt" to PyBuiltin("lt") { args, _ -> PythonStdlib.compareRelation("<", args[0], args[1], interp) },
            "le" to PyBuiltin("le") { args, _ -> PythonStdlib.compareRelation("<=", args[0], args[1], interp) },
            "gt" to PyBuiltin("gt") { args, _ -> PythonStdlib.compareRelation(">", args[0], args[1], interp) },
            "ge" to PyBuiltin("ge") { args, _ -> PythonStdlib.compareRelation(">=", args[0], args[1], interp) },
            "not_" to PyBuiltin("not_") { args, _ -> !PythonStdlib.isTruthy(args[0]) },
            "contains" to PyBuiltin("contains") { args, _ -> PythonStdlib.containsValue(args[0], args[1]) },
            "getitem" to PyBuiltin("getitem") { args, _ ->
                val container = args[0]
                val key = args[1]
                when (container) {
                    is PyTuple -> container.items[PythonStdlib.toLong(key).let { val i = it.toInt(); if (i < 0) container.items.size + i else i }]
                    is List<*> -> container[PythonStdlib.toLong(key).let { val i = it.toInt(); if (i < 0) container.size + i else i }]
                    is String -> container[PythonStdlib.toLong(key).let { val i = it.toInt(); if (i < 0) container.length + i else i }].toString()
                    is Map<*, *> -> container[key]
                    is PyInstance -> container.fields["_backing_map"]?.let { (it as? Map<*, *>)?.get(key) }
                        ?: container.fields["_backing_list"]?.let { (it as? List<*>)?.get(PythonStdlib.toLong(key).toInt()) }
                    else -> null
                }
            },
            "itemgetter" to PyBuiltin("itemgetter") { igArgs, _ ->
                if (igArgs.isEmpty()) throw PyInterpreterException("TypeError: itemgetter expected at least 1 argument, got 0", 0, "TypeError")
                fun fetchOne(obj: Any?, key: Any?): Any? = when (obj) {
                    is List<*> -> {
                        val idx = PythonStdlib.toLong(key).toInt()
                        obj[if (idx < 0) obj.size + idx else idx]
                    }
                    is PyTuple -> {
                        val idx = PythonStdlib.toLong(key).toInt()
                        obj.items[if (idx < 0) obj.items.size + idx else idx]
                    }
                    is String -> {
                        val idx = PythonStdlib.toLong(key).toInt()
                        obj[if (idx < 0) obj.length + idx else idx].toString()
                    }
                    is Map<*, *> -> obj[key]
                    is PyInstance -> obj.fields["_backing_map"]?.let { (it as? Map<*, *>)?.get(key) }
                        ?: obj.fields["_backing_list"]?.let {
                            val list = it as? List<*> ?: return@let null
                            val idx = PythonStdlib.toLong(key).toInt()
                            list[if (idx < 0) list.size + idx else idx]
                        }
                    else -> null
                }
                PyBuiltin("itemgetter_impl") { callArgs, _ ->
                    val obj = callArgs.firstOrNull()
                    if (igArgs.size == 1) fetchOne(obj, igArgs[0])
                    else PyTuple(igArgs.map { fetchOne(obj, it) })
                }
            },
            "attrgetter" to PyBuiltin("attrgetter") { agArgs, _ ->
                if (agArgs.isEmpty()) throw PyInterpreterException("TypeError: attrgetter expected at least 1 argument, got 0", 0, "TypeError")
                val attrs = agArgs.map { it?.toString() ?: "" }
                fun resolveDotted(obj: Any?, path: String): Any? {
                    var cur: Any? = obj
                    for (part in path.split('.')) {
                        cur = if (cur is PyInstance && cur.fields.containsKey(part)) cur.fields[part] else interp.resolveAttr(cur, part, 0)
                    }
                    return cur
                }
                PyBuiltin("attrgetter_impl") { callArgs, _ ->
                    val obj = callArgs.firstOrNull()
                    if (attrs.size == 1) resolveDotted(obj, attrs[0])
                    else PyTuple(attrs.map { resolveDotted(obj, it) })
                }
            },
            "methodcaller" to PyBuiltin("methodcaller") { args, kwargs ->
                val methodName = args.firstOrNull()?.toString() ?: ""
                val callArgs = args.drop(1)
                PyBuiltin("methodcaller_$methodName") { objArgs, _ ->
                    val target = objArgs.firstOrNull()
                    val bound = interp.resolveAttr(target, methodName, 0)
                    interp.callCallable(bound, callArgs, kwargs, 0)
                }
            }
        ))
    }

    private fun createInspectModule(interp: PythonInterpreter): PyModule {
        val paramCls = PyClass("Parameter", emptyList(), linkedMapOf(
            "POSITIONAL_ONLY" to 0L, "POSITIONAL_OR_KEYWORD" to 1L,
            "VAR_POSITIONAL" to 2L, "KEYWORD_ONLY" to 3L, "VAR_KEYWORD" to 4L
        ))
        val sigCls = PyClass("Signature", emptyList(), linkedMapOf())
        return PyModule("inspect", linkedMapOf(
            "Parameter" to paramCls,
            "Signature" to sigCls,
            "signature" to PyBuiltin("signature") { args, _ ->
                val fn = args.firstOrNull()
                val paramMap = linkedMapOf<String, Any?>()
                if (fn is PyFunction) {
                    for (p in fn.params) {
                        paramMap[p.name] = PyInstance(paramCls, linkedMapOf(
                            "name" to p.name,
                            "default" to (fn.evaluatedDefaults[p.name] ?: "empty"),
                            "kind" to 1L
                        ))
                    }
                }
                PyInstance(sigCls, linkedMapOf("parameters" to paramMap))
            },
            "isfunction" to PyBuiltin("isfunction") { args, _ ->
                val obj = args.firstOrNull()
                obj is PyFunction || obj is PyBoundMethod
            },
            "isclass" to PyBuiltin("isclass") { args, _ ->
                val obj = args.firstOrNull()
                obj is PyClass || obj is PyBuiltinType
            },
            "ismethod" to PyBuiltin("ismethod") { args, _ ->
                args.firstOrNull() is PyBoundMethod
            },
            "ismodule" to PyBuiltin("ismodule") { args, _ ->
                args.firstOrNull() is PyModule
            },
            "isbuiltin" to PyBuiltin("isbuiltin") { args, _ ->
                args.firstOrNull() is PyBuiltin
            },
            "getdoc" to PyBuiltin("getdoc") { args, _ ->
                when (val obj = args.firstOrNull()) {
                    is PyFunction -> obj.doc ?: ""
                    is PyClass -> obj.doc ?: ""
                    else -> ""
                }
            },
            "getmembers" to PyBuiltin("getmembers") { args, _ ->
                val obj = args.firstOrNull()
                val list = mutableListOf<Any?>()
                if (obj is PyModule) {
                    obj.members.forEach { (k, v) -> list.add(PyTuple(listOf(k, v))) }
                } else if (obj is PyClass) {
                    obj.members.forEach { (k, v) -> list.add(PyTuple(listOf(k, v))) }
                } else if (obj is PyInstance) {
                    obj.fields.forEach { (k, v) -> list.add(PyTuple(listOf(k, v))) }
                }
                list
            }
        ))
    }

    private fun createImportlibModule(workspaceDir: File?, interp: PythonInterpreter): PyModule {
        val utilMod = createImportlibUtilModule(workspaceDir, interp)
        val metaMod = createImportlibMetadataModule(interp)
        return PyModule("importlib", linkedMapOf(
            "import_module" to PyBuiltin("import_module") { args, _ ->
                val modName = args.firstOrNull()?.toString() ?: ""
                interp.loadModulePath(modName, 0)
            },
            "reload" to PyBuiltin("reload") { args, _ ->
                val mod = args.firstOrNull() as? PyModule
                mod?.name?.let { interp.loadModulePath(it, 0) } ?: mod
            },
            "util" to utilMod,
            "metadata" to metaMod
        ))
    }

    private fun createImportlibMetadataModule(interp: PythonInterpreter): PyModule {
        val notFoundCls = PyClass("PackageNotFoundError", listOf(PyClass("Exception", emptyList(), linkedMapOf())), linkedMapOf())
        return PyModule("importlib.metadata", linkedMapOf(
            "PackageNotFoundError" to notFoundCls,
            "version" to PyBuiltin("version") { args, _ ->
                val dist = args.firstOrNull()?.toString() ?: ""
                val dists = ImportResolver.scanInstalledDistMetadata(interp.sitePackagesDir)
                val target = ImportResolver.normalizeDistName(dist)
                val entry = dists.firstOrNull { ImportResolver.normalizeDistName(it.name) == target }
                entry?.version ?: throw PyInterpreterException("PackageNotFoundError: No package metadata was found for $dist", 0, "PackageNotFoundError")
            },
            "metadata" to PyBuiltin("metadata") { args, _ ->
                val dist = args.firstOrNull()?.toString() ?: ""
                val dists = ImportResolver.scanInstalledDistMetadata(interp.sitePackagesDir)
                val target = ImportResolver.normalizeDistName(dist)
                val entry = dists.firstOrNull { ImportResolver.normalizeDistName(it.name) == target }
                linkedMapOf<String, Any?>("Name" to (entry?.name ?: dist), "Version" to (entry?.version ?: "0.0.0"))
            },
            "distributions" to PyBuiltin("distributions") { _, _ ->
                val dists = ImportResolver.scanInstalledDistMetadata(interp.sitePackagesDir)
                dists.map { d ->
                    PyInstance(PyClass("Distribution", emptyList(), linkedMapOf()), linkedMapOf(
                        "name" to d.name,
                        "version" to d.version
                    ))
                }.toMutableList()
            }
        ))
    }

    private fun createImportlibUtilModule(workspaceDir: File?, interp: PythonInterpreter): PyModule {
        val specCls = PyClass("ModuleSpec", emptyList(), linkedMapOf())
        return PyModule("importlib.util", linkedMapOf(
            "find_spec" to PyBuiltin("find_spec") { args, _ ->
                val name = args.firstOrNull()?.toString() ?: ""
                PyInstance(specCls, linkedMapOf("name" to name))
            },
            "spec_from_file_location" to PyBuiltin("spec_from_file_location") { args, _ ->
                val name = args.getOrNull(0)?.toString() ?: ""
                val loc = args.getOrNull(1)?.toString() ?: ""
                PyInstance(specCls, linkedMapOf("name" to name, "origin" to loc))
            },
            "module_from_spec" to PyBuiltin("module_from_spec") { args, _ ->
                val spec = args.firstOrNull() as? PyInstance
                val name = spec?.fields?.get("name")?.toString() ?: "module"
                PyModule(name, linkedMapOf())
            }
        ))
    }

    private fun createWeakrefModule(): PyModule {
        val refCls = PyClass("ref", emptyList(), linkedMapOf())
        refCls.members["__call_override__"] = PyBuiltin("ref") { args, _ ->
            val target = args.firstOrNull()
            PyInstance(refCls, linkedMapOf(
                "__call_override__" to PyBuiltin("deref") { _, _ -> target }
            ))
        }
        val weakValDictCls = PyClass("WeakValueDictionary", emptyList(), linkedMapOf())
        weakValDictCls.members["__call_override__"] = PyBuiltin("WeakValueDictionary") { _, _ ->
            val map = ConcurrentHashMap<Any?, Any?>()
            PyInstance(weakValDictCls, linkedMapOf(
                "_backing_map" to map,
                "get" to PyBuiltin("get") { args, _ -> map[args[0]] }
            ))
        }
        return PyModule("weakref", linkedMapOf(
            "ref" to refCls,
            "WeakValueDictionary" to weakValDictCls,
            "finalize" to PyBuiltin("finalize") { _, _ -> null }
        ))
    }

    private fun createPlatformModule(): PyModule = PyModule("platform", linkedMapOf(
        "system" to PyBuiltin("system") { _, _ -> "Linux" },
        "machine" to PyBuiltin("machine") { _, _ -> "aarch64" },
        "python_version" to PyBuiltin("python_version") { _, _ -> "3.11.0" },
        "platform" to PyBuiltin("platform") { _, _ -> "Linux-Android-aarch64" },
        "processor" to PyBuiltin("processor") { _, _ -> "aarch64" }
    ))

    private fun createErrnoModule(): PyModule = PyModule("errno", linkedMapOf(
        "ENOENT" to 2L, "EACCES" to 13L, "EEXIST" to 17L, "EINVAL" to 22L,
        "errorcode" to linkedMapOf<Any?, Any?>(2L to "ENOENT", 13L to "EACCES", 17L to "EEXIST", 22L to "EINVAL")
    ))

    private fun createThreadingModule(): PyModule {
        val lockCls = PyClass("Lock", emptyList(), linkedMapOf(
            "acquire" to PyBuiltin("acquire") { _, _ -> true },
            "release" to PyBuiltin("release") { _, _ -> null },
            "__enter__" to PyBuiltin("__enter__") { _, _ -> true },
            "__exit__" to PyBuiltin("__exit__") { _, _ -> null }
        ))
        val threadCls = PyClass("Thread", emptyList(), linkedMapOf(
            "start" to PyBuiltin("start") { _, _ -> null },
            "join" to PyBuiltin("join") { _, _ -> null },
            "is_alive" to PyBuiltin("is_alive") { _, _ -> false }
        ))
        val eventCls = PyClass("Event", emptyList(), linkedMapOf(
            "is_set" to PyBuiltin("is_set") { _, _ -> true },
            "set" to PyBuiltin("set") { _, _ -> null },
            "clear" to PyBuiltin("clear") { _, _ -> null },
            "wait" to PyBuiltin("wait") { _, _ -> true }
        ))
        return PyModule("threading", linkedMapOf(
            "Lock" to lockCls,
            "RLock" to lockCls,
            "Thread" to threadCls,
            "Event" to eventCls,
            "local" to PyClass("local", emptyList(), linkedMapOf()),
            "current_thread" to PyBuiltin("current_thread") { _, _ ->
                PyInstance(threadCls, linkedMapOf("name" to "MainThread"))
            }
        ))
    }

    private fun createQueueModule(): PyModule {
        val emptyCls = PyClass("Empty", listOf(PyClass("Exception", emptyList(), linkedMapOf())), linkedMapOf())
        val fullCls = PyClass("Full", listOf(PyClass("Exception", emptyList(), linkedMapOf())), linkedMapOf())
        val queueCls = PyClass("Queue", emptyList(), linkedMapOf())
        queueCls.members["__call_override__"] = PyBuiltin("Queue") { initArgs, kwargs ->
            val maxsize = (kwargs["maxsize"] ?: initArgs.firstOrNull())?.let { PythonStdlib.toLong(it).toInt() } ?: 0
            val q = LinkedBlockingQueue<Any?>()
            fun putItem(v: Any?) {
                if (maxsize > 0 && q.size >= maxsize) throw PyInterpreterException("queue.Full", 0, "Full")
                q.put(v)
            }
            fun getItem(): Any? = q.poll() ?: throw PyInterpreterException("queue.Empty", 0, "Empty")
            PyInstance(queueCls, linkedMapOf(
                "maxsize" to maxsize.toLong(),
                "put" to PyBuiltin("put") { args, _ -> putItem(args[0]); null },
                "put_nowait" to PyBuiltin("put_nowait") { args, _ -> putItem(args[0]); null },
                "get" to PyBuiltin("get") { _, _ -> getItem() },
                "get_nowait" to PyBuiltin("get_nowait") { _, _ -> getItem() },
                "empty" to PyBuiltin("empty") { _, _ -> q.isEmpty() },
                "full" to PyBuiltin("full") { _, _ -> maxsize > 0 && q.size >= maxsize },
                "qsize" to PyBuiltin("qsize") { _, _ -> q.size.toLong() },
                "task_done" to PyBuiltin("task_done") { _, _ -> null },
                "join" to PyBuiltin("join") { _, _ -> null }
            ))
        }
        val lifoCls = PyClass("LifoQueue", emptyList(), linkedMapOf())
        lifoCls.members["__call_override__"] = PyBuiltin("LifoQueue") { initArgs, kwargs ->
            val maxsize = (kwargs["maxsize"] ?: initArgs.firstOrNull())?.let { PythonStdlib.toLong(it).toInt() } ?: 0
            val stack = java.util.ArrayDeque<Any?>()
            fun putItem(v: Any?) {
                synchronized(stack) {
                    if (maxsize > 0 && stack.size >= maxsize) throw PyInterpreterException("queue.Full", 0, "Full")
                    stack.addLast(v)
                }
            }
            fun getItem(): Any? = synchronized(stack) {
                if (stack.isEmpty()) throw PyInterpreterException("queue.Empty", 0, "Empty")
                stack.removeLast()
            }
            PyInstance(lifoCls, linkedMapOf(
                "maxsize" to maxsize.toLong(),
                "put" to PyBuiltin("put") { args, _ -> putItem(args[0]); null },
                "put_nowait" to PyBuiltin("put_nowait") { args, _ -> putItem(args[0]); null },
                "get" to PyBuiltin("get") { _, _ -> getItem() },
                "get_nowait" to PyBuiltin("get_nowait") { _, _ -> getItem() },
                "empty" to PyBuiltin("empty") { _, _ -> synchronized(stack) { stack.isEmpty() } },
                "full" to PyBuiltin("full") { _, _ -> synchronized(stack) { maxsize > 0 && stack.size >= maxsize } },
                "qsize" to PyBuiltin("qsize") { _, _ -> synchronized(stack) { stack.size.toLong() } },
                "task_done" to PyBuiltin("task_done") { _, _ -> null },
                "join" to PyBuiltin("join") { _, _ -> null }
            ))
        }
        val priorityCls = PyClass("PriorityQueue", emptyList(), linkedMapOf())
        priorityCls.members["__call_override__"] = PyBuiltin("PriorityQueue") { initArgs, kwargs ->
            val maxsize = (kwargs["maxsize"] ?: initArgs.firstOrNull())?.let { PythonStdlib.toLong(it).toInt() } ?: 0
            val cmp = Comparator<Any?> { a, b -> PythonStdlib.compareValues(a, b) }
            val pq = java.util.PriorityQueue<Any?>(cmp)
            fun putItem(v: Any?) {
                synchronized(pq) {
                    if (maxsize > 0 && pq.size >= maxsize) throw PyInterpreterException("queue.Full", 0, "Full")
                    pq.add(v)
                }
            }
            fun getItem(): Any? = synchronized(pq) {
                if (pq.isEmpty()) throw PyInterpreterException("queue.Empty", 0, "Empty")
                pq.poll()
            }
            PyInstance(priorityCls, linkedMapOf(
                "maxsize" to maxsize.toLong(),
                "put" to PyBuiltin("put") { args, _ -> putItem(args[0]); null },
                "put_nowait" to PyBuiltin("put_nowait") { args, _ -> putItem(args[0]); null },
                "get" to PyBuiltin("get") { _, _ -> getItem() },
                "get_nowait" to PyBuiltin("get_nowait") { _, _ -> getItem() },
                "empty" to PyBuiltin("empty") { _, _ -> synchronized(pq) { pq.isEmpty() } },
                "full" to PyBuiltin("full") { _, _ -> synchronized(pq) { maxsize > 0 && pq.size >= maxsize } },
                "qsize" to PyBuiltin("qsize") { _, _ -> synchronized(pq) { pq.size.toLong() } },
                "task_done" to PyBuiltin("task_done") { _, _ -> null },
                "join" to PyBuiltin("join") { _, _ -> null }
            ))
        }
        return PyModule("queue", linkedMapOf(
            "Queue" to queueCls,
            "LifoQueue" to lifoCls,
            "PriorityQueue" to priorityCls,
            "Empty" to emptyCls,
            "Full" to fullCls
        ))
    }

    private fun createTracebackModule(): PyModule = PyModule("traceback", linkedMapOf(
        "format_exc" to PyBuiltin("format_exc") { _, _ -> "" },
        "print_exc" to PyBuiltin("print_exc") { _, _ -> null },
        "format_stack" to PyBuiltin("format_stack") { _, _ -> mutableListOf<String>() }
    ))

    private fun createTempfileModule(workspaceDir: File?, sandboxed: Boolean): PyModule = PyModule("tempfile", linkedMapOf(
        "gettempdir" to PyBuiltin("gettempdir") { _, _ ->
            val base = if (sandboxed) {
                workspaceDir ?: throw PyInterpreterException("PermissionError: tempfile is unavailable without a workspace in sandboxed mode", 0, "PermissionError")
            } else File(System.getProperty("java.io.tmpdir") ?: "/tmp")
            base.path
        },
        "mkdtemp" to PyBuiltin("mkdtemp") { _, _ ->
            val base = if (sandboxed) {
                workspaceDir ?: throw PyInterpreterException("PermissionError: tempfile is unavailable without a workspace in sandboxed mode", 0, "PermissionError")
            } else File(System.getProperty("java.io.tmpdir") ?: "/tmp")
            var dir: File
            var attempts = 0
            do {
                if (++attempts > 16) {
                    throw PyInterpreterException("OSError: unable to create unique temporary directory", 0, "OSError")
                }
                dir = File(base, "tmp_${java.util.UUID.randomUUID().toString().replace("-", "").take(16)}")
            } while (dir.exists())
            dir.mkdirs()
            dir.path
        }
    ))

    private fun createGcModule(): PyModule = PyModule("gc", linkedMapOf(
        "collect" to PyBuiltin("collect") { _, _ -> 0L },
        "enable" to PyBuiltin("enable") { _, _ -> null },
        "disable" to PyBuiltin("disable") { _, _ -> null },
        "isenabled" to PyBuiltin("isenabled") { _, _ -> true }
    ))
}
