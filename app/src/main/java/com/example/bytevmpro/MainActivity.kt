package com.example.bytevmpro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque

// =================================================================
// 1. VM Instruction Set Architecture (命令セットアーキテクチャ)
// =================================================================

sealed interface OpCode {
    data class Push(val value: Int) : OpCode
    data class Load(val reg: String) : OpCode
    data class Store(val reg: String) : OpCode
    object Add : OpCode
    object Sub : OpCode
    object Mul : OpCode
    data class Jmp(val address: Int) : OpCode
    data class JmpIfZero(val address: Int) : OpCode
    object Print : OpCode
    object Halt : OpCode
}

// 実行用のパース済みプログラム
data class CompiledProgram(
    val instructions: List<OpCode>,
    val originalLines: List<String>,
    val lineMapping: Map<Int, Int> // OpCode Index -> Original Line Number
)

// =================================================================
// 2. Assembler & Parser (2パス・コンパイラ)
// =================================================================

class BytecodeAssembler {
    fun assemble(sourceCode: String): CompiledProgram {
        val rawLines = sourceCode.lines().map { it.trim() }

        // パス1: ラベルの抽出とアドレス解決 (Two-Pass Compilation)
        val labels = mutableMapOf<String, Int>()
        var instructionCount = 0

        for (line in rawLines) {
            val upperLine = line.uppercase()
            if (upperLine.isEmpty() || upperLine.startsWith("//")) continue
            if (upperLine.startsWith("LABEL ")) {
                val labelName = upperLine.removePrefix("LABEL ").trim()
                labels[labelName] = instructionCount
            } else {
                instructionCount++
            }
        }

        // パス2: 命令の生成 (ASTへの変換)
        val instructions = mutableListOf<OpCode>()
        val lineMapping = mutableMapOf<Int, Int>()
        var currentOpIndex = 0

        for ((lineIndex, line) in rawLines.withIndex()) {
            val upperLine = line.uppercase()
            if (upperLine.isEmpty() || upperLine.startsWith("//") || upperLine.startsWith("LABEL ")) continue

            val parts = upperLine.split("\\s+".toRegex())
            val op = parts[0]

            val opCode = when (op) {
                "PUSH" -> OpCode.Push(parts[1].toInt())
                "LOAD" -> OpCode.Load(parts[1])
                "STORE" -> OpCode.Store(parts[1])
                "ADD" -> OpCode.Add
                "SUB" -> OpCode.Sub
                "MUL" -> OpCode.Mul
                "PRINT" -> OpCode.Print
                "HALT" -> OpCode.Halt
                "JMP" -> {
                    val addr = labels[parts[1]] ?: parts[1].toIntOrNull() ?: throw IllegalArgumentException("不明なラベル: ${parts[1]}")
                    OpCode.Jmp(addr)
                }
                "JMP_IF_ZERO" -> {
                    val addr = labels[parts[1]] ?: parts[1].toIntOrNull() ?: throw IllegalArgumentException("不明なラベル: ${parts[1]}")
                    OpCode.JmpIfZero(addr)
                }
                else -> throw IllegalArgumentException("不明な命令: $op (行: ${lineIndex + 1})")
            }

            instructions.add(opCode)
            lineMapping[currentOpIndex] = lineIndex
            currentOpIndex++
        }

        // 末尾に暗黙の HALT を追加
        instructions.add(OpCode.Halt)
        lineMapping[currentOpIndex] = rawLines.size

        return CompiledProgram(instructions, rawLines, lineMapping)
    }
}

// =================================================================
// 3. Virtual Machine Execution Engine (仮想マシン・コア)
// =================================================================

data class VmSnapshot(
    val pc: Int, // Program Counter
    val currentLineIndex: Int, // UIハイライト用
    val stack: List<Int>,
    val registers: Map<String, Int>,
    val consoleOutput: List<String>,
    val isHalted: Boolean
)

class VirtualMachine {
    private val stack = ArrayDeque<Int>()
    private val registers = mutableMapOf<String, Int>()
    private val consoleOutput = mutableListOf<String>()
    private var pc = 0 // Program Counter
    private var isHalted = false

    fun reset() {
        stack.clear()
        registers.clear()
        consoleOutput.clear()
        pc = 0
        isHalted = false
    }

    fun step(program: CompiledProgram): VmSnapshot {
        if (isHalted || pc >= program.instructions.size) {
            isHalted = true
            return getSnapshot(program)
        }

        val instruction = program.instructions[pc]
        var nextPc = pc + 1

        try {
            when (instruction) {
                is OpCode.Push -> stack.push(instruction.value)
                is OpCode.Load -> stack.push(registers[instruction.reg] ?: 0)
                is OpCode.Store -> registers[instruction.reg] = stack.pop()
                is OpCode.Add -> {
                    val b = stack.pop(); val a = stack.pop()
                    stack.push(a + b)
                }
                is OpCode.Sub -> {
                    val b = stack.pop(); val a = stack.pop()
                    stack.push(a - b)
                }
                is OpCode.Mul -> {
                    val b = stack.pop(); val a = stack.pop()
                    stack.push(a * b)
                }
                is OpCode.Jmp -> nextPc = instruction.address
                is OpCode.JmpIfZero -> {
                    val condition = stack.pop()
                    if (condition == 0) nextPc = instruction.address
                }
                is OpCode.Print -> consoleOutput.add("OUT: ${stack.pop()}")
                is OpCode.Halt -> isHalted = true
            }
        } catch (e: Exception) {
            consoleOutput.add("RUNTIME ERROR: ${e.message}")
            isHalted = true
        }

        if (!isHalted) pc = nextPc

        return getSnapshot(program)
    }

    fun getSnapshot(program: CompiledProgram): VmSnapshot {
        return VmSnapshot(
            pc = pc,
            currentLineIndex = program.lineMapping[pc] ?: -1,
            stack = stack.toList(),
            registers = registers.toMap(),
            consoleOutput = consoleOutput.toList(),
            isHalted = isHalted
        )
    }
}

// =================================================================
// 4. State & Controller
// =================================================================

sealed interface VmUiState {
    object Editing : VmUiState
    data class Compiling(val message: String) : VmUiState
    data class Running(val program: CompiledProgram, val snapshot: VmSnapshot) : VmUiState
    data class Error(val message: String) : VmUiState
}

class VmController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val assembler = BytecodeAssembler()
    private val vm = VirtualMachine()

    private val _uiState = MutableStateFlow<VmUiState>(VmUiState.Editing)
    val uiState: StateFlow<VmUiState> = _uiState.asStateFlow()

    private var executionJob: Job? = null

    val defaultProgram = """
        // Nの階乗(Factorial)を計算するプログラム
        // 例: 5! = 120
        PUSH 5
        STORE N
        PUSH 1
        STORE RES
        
        LABEL LOOP_START
        LOAD N
        JMP_IF_ZERO LOOP_END
        
        // RES = RES * N
        LOAD RES
        LOAD N
        MUL
        STORE RES
        
        // N = N - 1
        LOAD N
        PUSH 1
        SUB
        STORE N
        
        JMP LOOP_START
        
        LABEL LOOP_END
        LOAD RES
        PRINT
        HALT
    """.trimIndent()

    fun resetToEdit() {
        executionJob?.cancel()
        vm.reset()
        _uiState.value = VmUiState.Editing
    }

    fun compileAndRun(sourceCode: String, speedMs: Long = 100L) {
        executionJob?.cancel()
        executionJob = scope.launch {
            _uiState.value = VmUiState.Compiling("アセンブラでコンパイル中...")
            delay(300)

            val result = runCatching { assembler.assemble(sourceCode) }

            result.onSuccess { program ->
                vm.reset()
                var snap = vm.getSnapshot(program)
                _uiState.value = VmUiState.Running(program, snap)

                // 仮想マシンの実行サイクルループ (Fetch-Decode-Execute)
                while (!snap.isHalted && isActive) {
                    delay(speedMs) // UI可視化のためのクロックサイクル遅延
                    snap = vm.step(program)
                    _uiState.value = VmUiState.Running(program, snap)
                }
            }.onFailure {
                _uiState.value = VmUiState.Error("構文エラー: ${it.message}")
            }
        }
    }
}

// =================================================================
// 5. UI Layer (Compose)
// =================================================================

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                ByteVmScreen()
            }
        }
    }
}

@Composable
fun ByteVmScreen() {
    val controller = remember { VmController() }
    val uiState by controller.uiState.collectAsState()

    var sourceCode by remember { mutableStateOf(controller.defaultProgram) }
    var executionSpeed by remember { mutableFloatStateOf(100f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // ヘッダー
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text("⚙️ ByteVM Pro", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("2パスアセンブラ ＆ スタックベース仮想マシン実行エンジン", color = Color(0xFF94A3B8), fontSize = 11.sp)
            }
        }

        // コードエディタ＆実行ボタン
        if (uiState is VmUiState.Editing || uiState is VmUiState.Error) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("💻 アセンブリコード (Custom ISA)", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))

                    OutlinedTextField(
                        value = sourceCode,
                        onValueChange = { sourceCode = it },
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color(0xFF34D399), unfocusedTextColor = Color(0xFF34D399)),
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text("⏳ 実行クロック速度 (ms/cycle): ${executionSpeed.toInt()}ms", color = Color.Gray, fontSize = 11.sp)
                    Slider(
                        value = executionSpeed,
                        onValueChange = { executionSpeed = it },
                        valueRange = 10f..500f,
                        colors = SliderDefaults.colors(thumbColor = Color(0xFF38BDF8), activeTrackColor = Color(0xFF0284C7))
                    )

                    if (uiState is VmUiState.Error) {
                        Text((uiState as VmUiState.Error).message, color = Color(0xFFF87171), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { controller.compileAndRun(sourceCode, executionSpeed.toLong()) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                    ) {
                        Text("▶️ コンパイル ＆ VM実行開始", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 仮想マシン実行画面
        if (uiState is VmUiState.Running || uiState is VmUiState.Compiling) {
            val isCompiling = uiState is VmUiState.Compiling
            val snap = (uiState as? VmUiState.Running)?.snapshot
            val prog = (uiState as? VmUiState.Running)?.program

            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Button(
                    onClick = { controller.resetToEdit() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF475569))
                ) {
                    Text("⏹️ 停止してエディタに戻る")
                }
                if (snap?.isHalted == true) {
                    Surface(color = Color(0xFF065F46), shape = RoundedCornerShape(8.dp)) {
                        Text("✅ 実行完了 (HALTED)", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                }
            }

            if (isCompiling) {
                CircularProgressIndicator(color = Color(0xFF38BDF8))
            } else if (snap != null && prog != null) {
                // VM 内部ステートの可視化
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {

                    // 左側: プログラムカウンタ ＆ コードトラッカー
                    Card(
                        modifier = Modifier.weight(1.5f).height(280.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF020617)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("📍 Program Counter: PC=${snap.pc}", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Divider(color = Color(0xFF334155), modifier = Modifier.padding(vertical = 8.dp))

                            LazyColumn {
                                itemsIndexed(prog.originalLines) { index, line ->
                                    val isCurrent = index == snap.currentLineIndex
                                    Text(
                                        text = "${index.toString().padStart(2, '0')} | $line",
                                        color = if (isCurrent) Color.Black else if (line.startsWith("//") || line.isEmpty()) Color.Gray else Color.White,
                                        modifier = Modifier.fillMaxWidth().background(if (isCurrent) Color(0xFFFDE047) else Color.Transparent),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }

                    // 右側: スタックメモリ ＆ レジスタ
                    Column(modifier = Modifier.weight(1f).height(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                        // レジスタ
                        Card(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("🗄️ Registers", color = Color(0xFF34D399), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                                snap.registers.forEach { (reg, value) ->
                                    Text("$reg = $value", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                }
                            }
                        }

                        // スタックメモリ
                        Card(
                            modifier = Modifier.fillMaxWidth().weight(1.5f),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("🥞 Stack Memory", color = Color(0xFFF472B6), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                                if (snap.stack.isEmpty()) {
                                    Text("(Empty)", color = Color.Gray, fontSize = 12.sp)
                                } else {
                                    snap.stack.forEachIndexed { i, v ->
                                        Text(if (i == 0) "➔ [ $v ] (TOP)" else "   [ $v ]", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // コンソール出力
                Card(
                    modifier = Modifier.fillMaxWidth().height(100.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Black),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("📺 Console Output (PRINT)", color = Color.Gray, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        LazyColumn {
                            itemsIndexed(snap.consoleOutput) { _, out ->
                                Text("> $out", color = Color(0xFF34D399), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}