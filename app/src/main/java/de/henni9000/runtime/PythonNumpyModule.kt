package de.henni9000.runtime

import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private const val MAX_NDARRAY_ELEMENTS = 1_000_000
private const val MAX_ARRAY_DEPTH = 32

class PyNdArray(
    val data: DoubleArray,
    val shape: List<Int>,
    val dtype: String = "float64"
) {
    val ndim: Int = shape.size
    val size: Int = data.size

    fun copy(): PyNdArray = PyNdArray(data.clone(), shape.toList(), dtype)

    fun tolist(): List<Any?> {
        if (ndim == 0) return listOf(if (data.isNotEmpty()) data[0] else 0.0)
        if (ndim == 1) return data.map { it }.toMutableList()
        val stride = if (ndim > 1) shape.drop(1).reduce { acc, v -> acc * v } else 1
        val result = mutableListOf<Any?>()
        val subShape = shape.drop(1)
        for (i in 0 until shape[0]) {
            val subData = data.copyOfRange(i * stride, (i + 1) * stride)
            result.add(PyNdArray(subData, subShape, dtype).tolist())
        }
        return result
    }

    override fun toString(): String = PythonNumpyModule.formatArray(this)
}

object PythonNumpyModule {

    private val rng = Random()

    fun createModule(name: String, interp: PythonInterpreter): PyModule? {
        val rootMembers = linkedMapOf<String, Any?>(
            "__name__" to "numpy",
            "__version__" to "1.26.4",
            "pi" to Math.PI,
            "e" to Math.E,
            "inf" to Double.POSITIVE_INFINITY,
            "nan" to Double.NaN,
            "ndarray" to PyClass("ndarray", emptyList(), linkedMapOf()),
            "float64" to "float64",
            "float32" to "float32",
            "int64" to "int64",
            "int32" to "int32",
            "array" to PyBuiltin("array") { args, kwargs ->
                makeArray(args.firstOrNull(), kwargs["dtype"]?.toString())
            },
            "asarray" to PyBuiltin("asarray") { args, kwargs ->
                val first = args.firstOrNull()
                if (first is PyNdArray) first else makeArray(first, kwargs["dtype"]?.toString())
            },
            "zeros" to PyBuiltin("zeros") { args, kwargs ->
                val sh = parseShape(args.firstOrNull())
                val sz = totalSize(sh)
                PyNdArray(DoubleArray(sz), sh, kwargs["dtype"]?.toString() ?: "float64")
            },
            "ones" to PyBuiltin("ones") { args, kwargs ->
                val sh = parseShape(args.firstOrNull())
                val sz = totalSize(sh)
                val d = DoubleArray(sz) { 1.0 }
                PyNdArray(d, sh, kwargs["dtype"]?.toString() ?: "float64")
            },
            "full" to PyBuiltin("full") { args, kwargs ->
                val sh = parseShape(args.firstOrNull())
                val fill = PythonStdlib.toDouble(args.getOrNull(1) ?: kwargs["fill_value"] ?: 0.0)
                val sz = totalSize(sh)
                val d = DoubleArray(sz) { fill }
                PyNdArray(d, sh, kwargs["dtype"]?.toString() ?: "float64")
            },
            "empty" to PyBuiltin("empty") { args, kwargs ->
                val sh = parseShape(args.firstOrNull())
                PyNdArray(DoubleArray(totalSize(sh)), sh, kwargs["dtype"]?.toString() ?: "float64")
            },
            "arange" to PyBuiltin("arange") { args, kwargs ->
                val start: Double
                val stop: Double
                val step: Double
                when (args.size) {
                    0 -> { start = 0.0; stop = 0.0; step = 1.0 }
                    1 -> { start = 0.0; stop = PythonStdlib.toDouble(args[0]); step = 1.0 }
                    2 -> { start = PythonStdlib.toDouble(args[0]); stop = PythonStdlib.toDouble(args[1]); step = 1.0 }
                    else -> {
                        start = PythonStdlib.toDouble(args[0])
                        stop = PythonStdlib.toDouble(args[1])
                        step = PythonStdlib.toDouble(args[2])
                    }
                }
                val vals = mutableListOf<Double>()
                if (!start.isFinite() || !stop.isFinite() || !step.isFinite()) {
                    throw PyInterpreterException("ValueError: arange arguments must be finite numbers", 0, "ValueError")
                }
                if (step == 0.0) {
                    throw PyInterpreterException("ZeroDivisionError: arange step must not be zero", 0, "ZeroDivisionError")
                }
                val estimated = if ((step > 0.0 && start < stop) || (step < 0.0 && start > stop)) {
                    ceil((stop - start) / step)
                } else 0.0
                if (!estimated.isFinite() || estimated > MAX_NDARRAY_ELEMENTS.toDouble()) {
                    throw PyInterpreterException("MemoryError: arange result exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
                }
                if (step > 0.0) {
                    var cur = start
                    while (cur < stop) {
                        if (vals.size >= MAX_NDARRAY_ELEMENTS) {
                            throw PyInterpreterException("MemoryError: arange result exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
                        }
                        val next = cur + step
                        if (next == cur) {
                            throw PyInterpreterException("ValueError: arange step is too small to make progress", 0, "ValueError")
                        }
                        vals.add(cur); cur = next
                    }
                } else if (step < 0.0) {
                    var cur = start
                    while (cur > stop) {
                        if (vals.size >= MAX_NDARRAY_ELEMENTS) {
                            throw PyInterpreterException("MemoryError: arange result exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
                        }
                        val next = cur + step
                        if (next == cur) {
                            throw PyInterpreterException("ValueError: arange step is too small to make progress", 0, "ValueError")
                        }
                        vals.add(cur); cur = next
                    }
                }
                PyNdArray(vals.toDoubleArray(), listOf(vals.size), kwargs["dtype"]?.toString() ?: "int64")
            },
            "linspace" to PyBuiltin("linspace") { args, _ ->
                val start = PythonStdlib.toDouble(args.getOrNull(0) ?: 0.0)
                val stop = PythonStdlib.toDouble(args.getOrNull(1) ?: 1.0)
                val numLong = args.getOrNull(2)?.let { PythonStdlib.toLong(it) } ?: 50L
                if (numLong < 0L) throw PyInterpreterException("ValueError: Number of samples, $numLong, must be non-negative.", 0, "ValueError")
                if (numLong > MAX_NDARRAY_ELEMENTS.toLong()) {
                    throw PyInterpreterException("MemoryError: linspace result exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
                }
                val num = numLong.toInt()
                if (num == 0) return@PyBuiltin PyNdArray(DoubleArray(0), listOf(0), "float64")
                val vals = DoubleArray(num)
                if (num == 1) {
                    vals[0] = start
                } else {
                    val step = (stop - start) / (num - 1)
                    for (i in 0 until num) vals[i] = start + i * step
                }
                PyNdArray(vals, listOf(num), "float64")
            },
            "eye" to PyBuiltin("eye") { args, _ ->
                val nLong = (args.firstOrNull()?.let { PythonStdlib.toLong(it) } ?: 1L).coerceAtLeast(1L)
                if (nLong > 1_000L || nLong * nLong > MAX_NDARRAY_ELEMENTS.toLong()) {
                    throw PyInterpreterException("MemoryError: eye matrix exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
                }
                val n = nLong.toInt()
                val d = DoubleArray(n * n)
                for (i in 0 until n) d[i * n + i] = 1.0
                PyNdArray(d, listOf(n, n), "float64")
            },
            "dot" to PyBuiltin("dot") { args, _ ->
                dot(args.getOrNull(0), args.getOrNull(1))
            },
            "matmul" to PyBuiltin("matmul") { args, _ ->
                dot(args.getOrNull(0), args.getOrNull(1))
            },
            "reshape" to PyBuiltin("reshape") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                val sh = parseShape(if (args.size > 2) args.drop(1) else args.getOrNull(1), allowNegative = true)
                reshape(arr, sh)
            },
            "transpose" to PyBuiltin("transpose") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                transpose(arr)
            },
            "mean" to PyBuiltin("mean") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                if (arr.data.isEmpty()) 0.0 else arr.data.sum() / arr.data.size
            },
            "std" to PyBuiltin("std") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                if (arr.data.isEmpty()) 0.0 else {
                    val m = arr.data.sum() / arr.data.size
                    sqrt(arr.data.sumOf { (it - m) * (it - m) } / arr.data.size)
                }
            },
            "var" to PyBuiltin("var") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                if (arr.data.isEmpty()) 0.0 else {
                    val m = arr.data.sum() / arr.data.size
                    arr.data.sumOf { (it - m) * (it - m) } / arr.data.size
                }
            },
            "sum" to PyBuiltin("sum") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                arr.data.sum()
            },
            "min" to PyBuiltin("min") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                arr.data.minOrNull() ?: 0.0
            },
            "max" to PyBuiltin("max") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                arr.data.maxOrNull() ?: 0.0
            },
            "sin" to PyBuiltin("sin") { args, _ -> applyUnary(args.firstOrNull()) { sin(it) } },
            "cos" to PyBuiltin("cos") { args, _ -> applyUnary(args.firstOrNull()) { cos(it) } },
            "tan" to PyBuiltin("tan") { args, _ -> applyUnary(args.firstOrNull()) { tan(it) } },
            "exp" to PyBuiltin("exp") { args, _ -> applyUnary(args.firstOrNull()) { exp(it) } },
            "log" to PyBuiltin("log") { args, _ -> applyUnary(args.firstOrNull()) { ln(it) } },
            "sqrt" to PyBuiltin("sqrt") { args, _ -> applyUnary(args.firstOrNull()) { sqrt(it) } },
            "abs" to PyBuiltin("abs") { args, _ -> applyUnary(args.firstOrNull()) { abs(it) } }
        )

        val randomMembers = linkedMapOf<String, Any?>(
            "__name__" to "numpy.random",
            "seed" to PyBuiltin("seed") { args, _ ->
                args.firstOrNull()?.let { rng.setSeed(PythonStdlib.toLong(it)) }
                null
            },
            "rand" to PyBuiltin("rand") { args, _ ->
                val sh = if (args.isEmpty()) listOf(1) else args.map { PythonStdlib.toLong(it).toInt() }
                if (sh.any { it < 0 }) throw PyInterpreterException("ValueError: negative dimensions are not allowed", 0, "ValueError")
                val sz = totalSize(sh)
                val d = DoubleArray(sz) { rng.nextDouble() }
                PyNdArray(d, sh, "float64")
            },
            "randn" to PyBuiltin("randn") { args, _ ->
                val sh = if (args.isEmpty()) listOf(1) else args.map { PythonStdlib.toLong(it).toInt() }
                if (sh.any { it < 0 }) throw PyInterpreterException("ValueError: negative dimensions are not allowed", 0, "ValueError")
                val sz = totalSize(sh)
                val d = DoubleArray(sz) { rng.nextGaussian() }
                PyNdArray(d, sh, "float64")
            },
            "randint" to PyBuiltin("randint") { args, kwargs ->
                val low = PythonStdlib.toLong(args.getOrNull(0) ?: 10L).toInt()
                val high = args.getOrNull(1)?.let { PythonStdlib.toLong(it).toInt() } ?: low
                val (actualLow, actualHigh) = if (args.size <= 1) 0 to low else low to high
                val sizeArg = kwargs["size"] ?: args.getOrNull(2)
                if (sizeArg == null) {
                    (actualLow + rng.nextInt((actualHigh - actualLow).coerceAtLeast(1))).toLong()
                } else {
                    val sh = parseShape(sizeArg)
                    val sz = totalSize(sh)
                    val d = DoubleArray(sz) { (actualLow + rng.nextInt((actualHigh - actualLow).coerceAtLeast(1))).toDouble() }
                    PyNdArray(d, sh, "int64")
                }
            }
        )

        val linalgMembers = linkedMapOf<String, Any?>(
            "__name__" to "numpy.linalg",
            "norm" to PyBuiltin("norm") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                sqrt(arr.data.sumOf { it * it })
            },
            "inv" to PyBuiltin("inv") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                if (arr.ndim != 2 || arr.shape[0] != arr.shape[1] || arr.shape[0] != 2) {
                    throw PyInterpreterException("LinAlgError: only 2x2 matrix inversion is implemented", 0, "LinAlgError")
                }
                val a = arr.data[0]; val b = arr.data[1]; val c = arr.data[2]; val d = arr.data[3]
                val det = a * d - b * c
                if (abs(det) < 1e-12) throw PyInterpreterException("LinAlgError: Singular matrix", 0, "LinAlgError")
                val invData = doubleArrayOf(d / det, -b / det, -c / det, a / det)
                PyNdArray(invData, listOf(2, 2), "float64")
            },
            "det" to PyBuiltin("det") { args, _ ->
                val arr = args.firstOrNull() as? PyNdArray ?: makeArray(args.firstOrNull())
                if (arr.ndim != 2 || arr.shape[0] != arr.shape[1]) {
                    throw PyInterpreterException("LinAlgError: Array must be square 2D matrix", 0, "LinAlgError")
                }
                when (arr.shape[0]) {
                    0 -> 1.0
                    1 -> arr.data[0]
                    2 -> arr.data[0] * arr.data[3] - arr.data[1] * arr.data[2]
                    3 -> {
                        val m = arr.data
                        m[0] * (m[4] * m[8] - m[5] * m[7]) -
                            m[1] * (m[3] * m[8] - m[5] * m[6]) +
                            m[2] * (m[3] * m[7] - m[4] * m[6])
                    }
                    else -> throw PyInterpreterException("LinAlgError: determinant only implemented up to 3x3 matrices", 0, "LinAlgError")
                }
            }
        )

        val randomModule = PyModule("numpy.random", randomMembers)
        val linalgModule = PyModule("numpy.linalg", linalgMembers)
        rootMembers["random"] = randomModule
        rootMembers["linalg"] = linalgModule

        return when (name.lowercase()) {
            "numpy" -> PyModule("numpy", rootMembers)
            "numpy.random" -> randomModule
            "numpy.linalg" -> linalgModule
            else -> null
        }
    }

    fun makeArray(obj: Any?, dtype: String? = null): PyNdArray {
        if (obj is PyNdArray) return if (dtype != null) PyNdArray(obj.data.clone(), obj.shape.toList(), dtype) else obj.copy()
        val shape = mutableListOf<Int>()
        val flat = mutableListOf<Double>()
        fun extract(current: Any?, depth: Int) {
            if (depth > MAX_ARRAY_DEPTH) {
                throw PyInterpreterException("RecursionError: maximum array nesting depth exceeded", 0, "RecursionError")
            }
            val iter = when (current) {
                is List<*> -> current
                is PyTuple -> current.items
                is Iterable<*> -> current.toList()
                else -> null
            }
            if (iter != null) {
                if (shape.size <= depth) shape.add(iter.size)
                for (item in iter) extract(item, depth + 1)
            } else {
                if (flat.size >= MAX_NDARRAY_ELEMENTS) {
                    throw PyInterpreterException("MemoryError: array exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
                }
                flat.add(PythonStdlib.toDouble(current))
            }
        }
        extract(obj, 0)
        val finalShape = if (shape.isEmpty()) listOf(flat.size) else shape
        return PyNdArray(flat.toDoubleArray(), finalShape, dtype ?: "float64")
    }

    private fun parseShape(v: Any?, allowNegative: Boolean = false): List<Int> {
        fun norm(x: Any?): Int {
            val nLong = PythonStdlib.toLong(x)
            if (nLong > MAX_NDARRAY_ELEMENTS.toLong() || nLong < Int.MIN_VALUE.toLong()) {
                throw PyInterpreterException("MemoryError: array dimension $nLong exceeds limit", 0, "MemoryError")
            }
            val n = nLong.toInt()
            return if (allowNegative) n else n.coerceAtLeast(0)
        }
        return when (v) {
            is Number -> listOf(norm(v))
            is List<*> -> v.map(::norm)
            is PyTuple -> v.items.map(::norm)
            else -> listOf(1)
        }
    }

    private fun totalSize(shape: List<Int>): Int {
        if (shape.isEmpty()) return 0
        var acc = 1L
        for (d in shape) {
            if (d < 0) throw PyInterpreterException("ValueError: negative dimension $d not allowed", 0, "ValueError")
            if (d == 0) return 0
            if (acc > MAX_NDARRAY_ELEMENTS.toLong() / d.toLong()) {
                throw PyInterpreterException("MemoryError: array shape $shape exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
            }
            acc *= d.toLong()
        }
        return acc.toInt()
    }

    fun reshape(arr: PyNdArray, newShape: List<Int>): PyNdArray {
        val inferred = newShape.toMutableList()
        val negIndices = inferred.indices.filter { inferred[it] < 0 }
        if (negIndices.size > 1) {
            throw PyInterpreterException("ValueError: can only specify one unknown dimension", 0, "ValueError")
        }
        if (negIndices.size == 1) {
            val idx = negIndices[0]
            val knownProd = inferred.filterIndexed { i, _ -> i != idx }.fold(1) { a, b -> a * b }
            if (knownProd == 0 || arr.size % knownProd != 0) {
                throw PyInterpreterException("ValueError: cannot reshape array of size ${arr.size} into shape $newShape", 0, "ValueError")
            }
            inferred[idx] = arr.size / knownProd
        }
        val total = totalSize(inferred)
        if (total != arr.size) {
            throw PyInterpreterException("ValueError: cannot reshape array of size ${arr.size} into shape $newShape", 0, "ValueError")
        }
        return PyNdArray(arr.data.clone(), inferred, arr.dtype)
    }

    fun transpose(arr: PyNdArray): PyNdArray {
        if (arr.ndim <= 1) return arr.copy()
        if (arr.ndim == 2) {
            val rows = arr.shape[0]
            val cols = arr.shape[1]
            val out = DoubleArray(arr.size)
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    out[c * rows + r] = arr.data[r * cols + c]
                }
            }
            return PyNdArray(out, listOf(cols, rows), arr.dtype)
        }
        val newShape = arr.shape.reversed()
        val out = DoubleArray(arr.size)
        val oldStrides = computeStrides(arr.shape)
        val newStrides = computeStrides(newShape)
        val coords = IntArray(arr.ndim)
        for (flat in 0 until arr.size) {
            var rem = flat
            for (d in 0 until arr.ndim) {
                coords[d] = if (oldStrides[d] == 0) 0 else rem / oldStrides[d]
                rem %= if (oldStrides[d] == 0) 1 else oldStrides[d]
            }
            var newFlat = 0
            for (d in 0 until arr.ndim) {
                newFlat += coords[arr.ndim - 1 - d] * newStrides[d]
            }
            out[newFlat] = arr.data[flat]
        }
        return PyNdArray(out, newShape, arr.dtype)
    }

    private fun computeStrides(shape: List<Int>): IntArray {
        val strides = IntArray(shape.size)
        var acc = 1
        for (i in shape.lastIndex downTo 0) {
            strides[i] = acc
            acc *= shape[i]
        }
        return strides
    }

    fun dot(a: Any?, b: Any?): Any {
        val isScalarA = a is Number || a is Boolean
        val isScalarB = b is Number || b is Boolean
        if (isScalarA && isScalarB) {
            return PythonStdlib.toDouble(a) * PythonStdlib.toDouble(b)
        }
        if (isScalarA) {
            val s = PythonStdlib.toDouble(a)
            val arrB = b as? PyNdArray ?: makeArray(b)
            return PyNdArray(DoubleArray(arrB.size) { s * arrB.data[it] }, arrB.shape, "float64")
        }
        if (isScalarB) {
            val s = PythonStdlib.toDouble(b)
            val arrA = a as? PyNdArray ?: makeArray(a)
            return PyNdArray(DoubleArray(arrA.size) { arrA.data[it] * s }, arrA.shape, "float64")
        }
        val arrA = a as? PyNdArray ?: makeArray(a)
        val arrB = b as? PyNdArray ?: makeArray(b)
        if (arrA.ndim == 0 && arrB.ndim == 0) {
            return (arrA.data.firstOrNull() ?: 0.0) * (arrB.data.firstOrNull() ?: 0.0)
        }
        if (arrA.ndim == 0) {
            val s = arrA.data.firstOrNull() ?: 0.0
            return PyNdArray(DoubleArray(arrB.size) { s * arrB.data[it] }, arrB.shape, "float64")
        }
        if (arrB.ndim == 0) {
            val s = arrB.data.firstOrNull() ?: 0.0
            return PyNdArray(DoubleArray(arrA.size) { arrA.data[it] * s }, arrA.shape, "float64")
        }
        if (arrA.ndim == 1 && arrB.ndim == 1) {
            if (arrA.size != arrB.size) {
                throw PyInterpreterException("ValueError: shapes (${arrA.size},) and (${arrB.size},) not aligned", 0, "ValueError")
            }
            var sum = 0.0
            for (i in 0 until arrA.size) sum += arrA.data[i] * arrB.data[i]
            return sum
        }
        if (arrA.ndim == 2 && arrB.ndim == 1) {
            val (rA, cA) = arrA.shape[0] to arrA.shape[1]
            if (cA != arrB.size) {
                throw PyInterpreterException("ValueError: shapes ($rA,$cA) and (${arrB.size},) not aligned", 0, "ValueError")
            }
            val res = DoubleArray(rA)
            for (i in 0 until rA) {
                var s = 0.0
                for (k in 0 until cA) {
                    s += arrA.data[i * cA + k] * arrB.data[k]
                }
                res[i] = s
            }
            return PyNdArray(res, listOf(rA), "float64")
        }
        if (arrA.ndim == 1 && arrB.ndim == 2) {
            val (rB, cB) = arrB.shape[0] to arrB.shape[1]
            if (arrA.size != rB) {
                throw PyInterpreterException("ValueError: shapes (${arrA.size},) and ($rB,$cB) not aligned", 0, "ValueError")
            }
            val res = DoubleArray(cB)
            for (j in 0 until cB) {
                var s = 0.0
                for (k in 0 until rB) {
                    s += arrA.data[k] * arrB.data[k * cB + j]
                }
                res[j] = s
            }
            return PyNdArray(res, listOf(cB), "float64")
        }
        if (arrA.ndim == 2 && arrB.ndim == 2) {
            val (rA, cA) = arrA.shape[0] to arrA.shape[1]
            val (rB, cB) = arrB.shape[0] to arrB.shape[1]
            if (cA != rB) throw PyInterpreterException("ValueError: shapes ($rA,$cA) and ($rB,$cB) not aligned", 0, "ValueError")
            if (rA.toLong() * cB.toLong() > MAX_NDARRAY_ELEMENTS.toLong()) {
                throw PyInterpreterException("MemoryError: dot product output exceeds $MAX_NDARRAY_ELEMENTS elements", 0, "MemoryError")
            }
            val res = DoubleArray(rA * cB)
            for (i in 0 until rA) {
                for (j in 0 until cB) {
                    var s = 0.0
                    for (k in 0 until cA) {
                        s += arrA.data[i * cA + k] * arrB.data[k * cB + j]
                    }
                    res[i * cB + j] = s
                }
            }
            return PyNdArray(res, listOf(rA, cB), "float64")
        }
        throw PyInterpreterException("ValueError: shapes ${arrA.shape} and ${arrB.shape} not aligned for dot", 0, "ValueError")
    }

    fun applyBinary(op: String, left: Any?, right: Any?, line: Int): Any? {
        if (op == "@") return dot(left, right)
        val arrL = left as? PyNdArray
        val arrR = right as? PyNdArray
        if (arrL != null && arrR != null) {
            val ndim = maxOf(arrL.ndim, arrR.ndim)
            val padL = List(ndim - arrL.ndim) { 1 } + arrL.shape
            val padR = List(ndim - arrR.ndim) { 1 } + arrR.shape
            val outShape = MutableList(ndim) { 0 }
            for (d in 0 until ndim) {
                val dl = padL[d]
                val dr = padR[d]
                outShape[d] = when {
                    dl == dr -> dl
                    dl == 1 -> dr
                    dr == 1 -> dl
                    else -> throw PyInterpreterException(
                        "ValueError: operands could not be broadcast together with shapes ${arrL.shape} ${arrR.shape}",
                        line,
                        "ValueError"
                    )
                }
            }
            val outSize = totalSize(outShape)
            if (outSize == 0) {
                return PyNdArray(DoubleArray(0), outShape, arrL.dtype)
            }
            val stridesOut = computeStrides(outShape)
            val stridesL = computeStrides(padL)
            val stridesR = computeStrides(padR)
            val d = DoubleArray(outSize)
            for (i in 0 until outSize) {
                var rem = i
                var idxL = 0
                var idxR = 0
                for (dim in 0 until ndim) {
                    val coord = rem / stridesOut[dim]
                    rem %= stridesOut[dim]
                    if (padL[dim] > 1) idxL += coord * stridesL[dim]
                    if (padR[dim] > 1) idxR += coord * stridesR[dim]
                }
                d[i] = computeBinaryOp(op, arrL.data[idxL], arrR.data[idxR])
            }
            return PyNdArray(d, outShape, arrL.dtype)
        }
        if (arrL != null) {
            val scalar = PythonStdlib.toDouble(right)
            val d = DoubleArray(arrL.size) { computeBinaryOp(op, arrL.data[it], scalar) }
            return PyNdArray(d, arrL.shape, arrL.dtype)
        }
        if (arrR != null) {
            val scalar = PythonStdlib.toDouble(left)
            val d = DoubleArray(arrR.size) { computeBinaryOp(op, scalar, arrR.data[it]) }
            return PyNdArray(d, arrR.shape, arrR.dtype)
        }
        return null
    }

    private fun computeBinaryOp(op: String, a: Double, b: Double): Double = when (op) {
        "+" -> a + b
        "-" -> a - b
        "*" -> a * b
        "/" -> if (b == 0.0) Double.NaN else a / b
        "//" -> if (b == 0.0) Double.NaN else kotlin.math.floor(a / b)
        "%" -> a % b
        "**" -> a.pow(b)
        "==" -> if (a == b) 1.0 else 0.0
        "!=" -> if (a != b) 1.0 else 0.0
        "<" -> if (a < b) 1.0 else 0.0
        "<=" -> if (a <= b) 1.0 else 0.0
        ">" -> if (a > b) 1.0 else 0.0
        ">=" -> if (a >= b) 1.0 else 0.0
        else -> 0.0
    }

    private fun applyUnary(v: Any?, fn: (Double) -> Double): Any {
        val arr = v as? PyNdArray ?: makeArray(v)
        val d = DoubleArray(arr.size) { fn(arr.data[it]) }
        return PyNdArray(d, arr.shape, arr.dtype)
    }

    fun indexArray(arr: PyNdArray, key: Any?, line: Int): Any? {
        if (key is PyTuple) {
            return indexTupleAxis(arr, key.items, 0, 0, line)
        }
        if (key is Number) {
            val idx = PythonStdlib.toLong(key).toInt()
            val normIdx = if (idx < 0) idx + (arr.shape.firstOrNull() ?: 0) else idx
            if (arr.ndim <= 1) {
                if (normIdx !in arr.data.indices) throw PyInterpreterException("IndexError: index $idx is out of bounds", line, "IndexError")
                return arr.data[normIdx]
            }
            if (normIdx !in 0 until arr.shape[0]) {
                throw PyInterpreterException("IndexError: index $idx is out of bounds for axis 0 with size ${arr.shape[0]}", line, "IndexError")
            }
            val stride = arr.shape.drop(1).reduce { acc, v -> acc * v }
            val subData = arr.data.copyOfRange(normIdx * stride, (normIdx + 1) * stride)
            return PyNdArray(subData, arr.shape.drop(1), arr.dtype)
        }
        if (key is PySlice) {
            return sliceArray(arr, key.start, key.stop, key.step, line)
        }
        return arr
    }

    private fun indexTupleAxis(arr: PyNdArray, keys: List<Any?>, keyIdx: Int, axis: Int, line: Int): Any? {
        if (keyIdx >= keys.size) return arr
        if (axis >= arr.ndim) throw PyInterpreterException("IndexError: too many indices for array", line, "IndexError")
        val k = keys[keyIdx]
        if (k is Number) {
            val dim = arr.shape[axis]
            val raw = PythonStdlib.toLong(k).toInt()
            val norm = if (raw < 0) raw + dim else raw
            if (norm !in 0 until dim) {
                throw PyInterpreterException("IndexError: index $raw is out of bounds for axis $axis with size $dim", line, "IndexError")
            }
            if (arr.ndim == 1) {
                val scalar = arr.data[norm]
                if (keyIdx + 1 < keys.size) throw PyInterpreterException("IndexError: too many indices for array", line, "IndexError")
                return scalar
            }
            val innerStride = if (axis + 1 < arr.ndim) arr.shape.drop(axis + 1).reduce { a, b -> a * b } else 1
            val outerCount = if (axis > 0) arr.shape.take(axis).reduce { a, b -> a * b } else 1
            val newShape = arr.shape.toMutableList().apply { removeAt(axis) }
            val newData = DoubleArray(outerCount * innerStride)
            val fullAxisBlock = dim * innerStride
            for (outer in 0 until outerCount) {
                val srcStart = outer * fullAxisBlock + norm * innerStride
                System.arraycopy(arr.data, srcStart, newData, outer * innerStride, innerStride)
            }
            val reduced = PyNdArray(newData, newShape, arr.dtype)
            return indexTupleAxis(reduced, keys, keyIdx + 1, axis, line)
        }
        if (k is PySlice) {
            val dim = arr.shape[axis]
            val step = k.step?.let { PythonStdlib.toLong(it).toInt() } ?: 1
            if (step == 0) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
            var start = k.start?.let { PythonStdlib.toLong(it).toInt() } ?: if (step > 0) 0 else dim - 1
            var stop = k.stop?.let { PythonStdlib.toLong(it).toInt() } ?: if (step > 0) dim else -1
            if (start < 0) start += dim
            if (stop < 0 && k.stop != null) stop += dim
            if (step > 0) {
                start = start.coerceIn(0, dim)
                stop = stop.coerceIn(0, dim)
            } else {
                start = start.coerceIn(-1, dim - 1)
                stop = stop.coerceIn(-1, dim - 1)
            }
            val indices = mutableListOf<Int>()
            var cur = start
            if (step > 0) {
                while (cur < stop) { indices.add(cur); cur += step }
            } else {
                while (cur > stop) { indices.add(cur); cur += step }
            }
            val innerStride = if (axis + 1 < arr.ndim) arr.shape.drop(axis + 1).reduce { a, b -> a * b } else 1
            val outerCount = if (axis > 0) arr.shape.take(axis).reduce { a, b -> a * b } else 1
            val newShape = arr.shape.toMutableList().apply { set(axis, indices.size) }
            val newData = DoubleArray(outerCount * indices.size * innerStride)
            val oldAxisBlock = dim * innerStride
            val newAxisBlock = indices.size * innerStride
            for (outer in 0 until outerCount) {
                for (i in indices.indices) {
                    val srcStart = outer * oldAxisBlock + indices[i] * innerStride
                    val dstStart = outer * newAxisBlock + i * innerStride
                    System.arraycopy(arr.data, srcStart, newData, dstStart, innerStride)
                }
            }
            val sliced = PyNdArray(newData, newShape, arr.dtype)
            return indexTupleAxis(sliced, keys, keyIdx + 1, axis + 1, line)
        }
        return arr
    }

    fun sliceArray(arr: PyNdArray, startVal: Any?, stopVal: Any?, stepVal: Any?, line: Int): Any? {
        val len = arr.shape.firstOrNull() ?: 0
        val step = stepVal?.let { PythonStdlib.toLong(it).toInt() } ?: 1
        if (step == 0) throw PyInterpreterException("ValueError: slice step cannot be zero", line, "ValueError")
        var start = startVal?.let { PythonStdlib.toLong(it).toInt() } ?: if (step > 0) 0 else len - 1
        var stop = stopVal?.let { PythonStdlib.toLong(it).toInt() } ?: if (step > 0) len else -1
        if (start < 0) start += len
        if (stop < 0 && stopVal != null) stop += len
        if (step > 0) {
            start = start.coerceIn(0, len)
            stop = stop.coerceIn(0, len)
        } else {
            start = start.coerceIn(-1, len - 1)
            stop = stop.coerceIn(-1, len - 1)
        }

        val indices = mutableListOf<Int>()
        var cur = start
        if (step > 0) {
            while (cur < stop) { indices.add(cur); cur += step }
        } else {
            while (cur > stop) { indices.add(cur); cur += step }
        }

        if (arr.ndim <= 1) {
            val d = DoubleArray(indices.size) { arr.data[indices[it]] }
            return PyNdArray(d, listOf(indices.size), arr.dtype)
        }
        val stride = arr.shape.drop(1).reduce { acc, v -> acc * v }
        val d = DoubleArray(indices.size * stride)
        for (i in indices.indices) {
            System.arraycopy(arr.data, indices[i] * stride, d, i * stride, stride)
        }
        val newShape = listOf(indices.size) + arr.shape.drop(1)
        return PyNdArray(d, newShape, arr.dtype)
    }

    fun resolveAttr(arr: PyNdArray, attr: String, line: Int): Any? = when (attr) {
        "shape" -> PyTuple(arr.shape.map { it.toLong() })
        "ndim" -> arr.ndim.toLong()
        "size" -> arr.size.toLong()
        "dtype" -> arr.dtype
        "T" -> transpose(arr)
        "tolist" -> PyBuiltin("tolist") { _, _ -> arr.tolist() }
        "copy" -> PyBuiltin("copy") { _, _ -> arr.copy() }
        "reshape" -> PyBuiltin("reshape") { args, _ ->
            val sh = parseShape(if (args.size > 1) args else args.firstOrNull(), allowNegative = true)
            reshape(arr, sh)
        }
        "flatten" -> PyBuiltin("flatten") { _, _ -> PyNdArray(arr.data.clone(), listOf(arr.size), arr.dtype) }
        "mean" -> PyBuiltin("mean") { _, _ -> if (arr.data.isEmpty()) 0.0 else arr.data.sum() / arr.data.size }
        "std" -> PyBuiltin("std") { _, _ ->
            if (arr.data.isEmpty()) 0.0 else {
                val m = arr.data.sum() / arr.data.size
                sqrt(arr.data.sumOf { (it - m) * (it - m) } / arr.data.size)
            }
        }
        "sum" -> PyBuiltin("sum") { _, _ -> arr.data.sum() }
        "min" -> PyBuiltin("min") { _, _ -> arr.data.minOrNull() ?: 0.0 }
        "max" -> PyBuiltin("max") { _, _ -> arr.data.maxOrNull() ?: 0.0 }
        else -> throw PyInterpreterException("AttributeError: 'numpy.ndarray' object has no attribute '$attr'", line, "AttributeError")
    }

    fun iterate(arr: PyNdArray): Iterable<Any?> = if (arr.ndim <= 1) arr.data.map { it } else arr.tolist()

    fun formatArray(arr: PyNdArray): String = if (arr.ndim <= 1) {
        "array([${arr.data.joinToString(", ") { PythonStdlib.formatPyDouble(it) }}])"
    } else {
        "array(${PythonStdlib.formatPyStr(arr.tolist())})"
    }

    fun arraysEqual(a: PyNdArray, b: PyNdArray): Boolean {
        if (a.shape != b.shape) return false
        return a.data.contentEquals(b.data)
    }

    fun contains(arr: PyNdArray, needle: Any?): Boolean {
        val target = PythonStdlib.toDouble(needle)
        return arr.data.any { it == target }
    }
}
