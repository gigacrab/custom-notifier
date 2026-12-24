// src/core/isa.js
var R = (f3, f7 = 0) => ({ fmt: "R", op: 51, f3, f7 });
var I = (f3) => ({ fmt: "I", op: 19, f3 });
var SH = (f3, f7 = 0) => ({ fmt: "I", op: 19, f3, f7, shift: true });
var L = (f3, size, signed) => ({ fmt: "I", op: 3, f3, load: true, size, signed });
var S = (f3, size) => ({ fmt: "S", op: 35, f3, store: true, size });
var B = (f3) => ({ fmt: "B", op: 99, f3, branch: true });
var ISA = {
  lw: L(2, 4, true),
  lh: L(1, 2, true),
  lhu: L(5, 2, false),
  lb: L(0, 1, true),
  lbu: L(4, 1, false),
  sw: S(2, 4),
  sh: S(1, 2),
  sb: S(0, 1),
  addi: I(0),
  add: R(0),
  sub: R(0, 32),
  andi: I(7),
  ori: I(6),
  xori: I(4),
  and: R(7),
  or: R(6),
  xor: R(4),
  slli: SH(1),
  srli: SH(5),
  srai: SH(5, 32),
  sll: R(1),
  srl: R(5),
  sra: R(5, 32),
  slti: I(2),
  sltiu: I(3),
  slt: R(2),
  sltu: R(3),
  beq: B(0),
  bne: B(1),
  blt: B(4),
  bge: B(5),
  bltu: B(6),
  bgeu: B(7),
  jal: { fmt: "J", op: 111, jump: true },
  jalr: { fmt: "I", op: 103, f3: 0, jump: true, load: false },
  lui: { fmt: "U", op: 55 },
  auipc: { fmt: "U", op: 23 }
};
var NAMES = Object.keys(ISA);
var ABI = [
  "zero",
  "ra",
  "sp",
  "gp",
  "tp",
  "t0",
  "t1",
  "t2",
  "s0",
  "s1",
  "a0",
  "a1",
  "a2",
  "a3",
  "a4",
  "a5",
  "a6",
  "a7",
  "s2",
  "s3",
  "s4",
  "s5",
  "s6",
  "s7",
  "s8",
  "s9",
  "s10",
  "s11",
  "t3",
  "t4",
  "t5",
  "t6"
];
function operands(op) {
  const d = ISA[op];
  if (d.fmt === "R") return ["rd", "rs1", "rs2"];
  if (d.load) return ["rd", "imm", "rs1"];
  if (d.store) return ["rs2", "imm", "rs1"];
  if (op === "jalr") return ["rd", "imm", "rs1"];
  if (d.branch) return ["rs1", "rs2", "to"];
  if (op === "jal") return ["rd", "to"];
  if (d.fmt === "U") return ["rd", "imm"];
  return ["rd", "rs1", "imm"];
}
function immRange(op) {
  const d = ISA[op];
  if (d.shift) return [0, 31];
  if (d.fmt === "U") return [0, 1048575];
  if (d.fmt === "B") return [-4096, 4094];
  if (d.fmt === "J") return [-1048576, 1048574];
  return [-2048, 2047];
}
function encode({ op, rd = 0, rs1 = 0, rs2 = 0, imm = 0 }) {
  const d = ISA[op];
  const f3 = (d.f3 || 0) << 12, a = rs1 << 15, b = rs2 << 20, c = rd << 7;
  switch (d.fmt) {
    case "R":
      return (d.f7 << 25 | b | a | f3 | c | d.op) >>> 0;
    case "I":
      return ((d.shift ? d.f7 << 5 | imm & 31 : imm & 4095) << 20 | a | f3 | c | d.op) >>> 0;
    case "S":
      return ((imm >> 5 & 127) << 25 | b | a | f3 | (imm & 31) << 7 | d.op) >>> 0;
    case "B":
      return ((imm >> 12 & 1) << 31 | (imm >> 5 & 63) << 25 | b | a | f3 | (imm >> 1 & 15) << 8 | (imm >> 11 & 1) << 7 | d.op) >>> 0;
    case "U":
      return ((imm & 1048575) << 12 | c | d.op) >>> 0;
    default:
      return ((imm >> 20 & 1) << 31 | (imm >> 1 & 1023) << 21 | (imm >> 11 & 1) << 20 | (imm >> 12 & 255) << 12 | c | d.op) >>> 0;
  }
}

// src/core/cpu.js
var TERM = 256;
var LAMPS = 512;

// src/core/levels.js
var bytes = (s) => [...new TextEncoder().encode(s), 0];
var row = (list) => Object.fromEntries(list.map((v, i) => [i * 4, v]));
var _ = null;
var LEVELS = [
  {
    id: "copycat",
    name: "Copycat",
    friend: "neko",
    cells: 4,
    news: ["lw", "sw"],
    goal: "Copy the number at 0 to the spot at 4.",
    lesson: "The beach is memory. Every spot holds one number, and the small print under it is its address. To move a number, the crab first has to pick it up: `lw` reads a spot into a shell he carries, and `sw` writes a shell back onto the sand.",
    beaches: (r) => [[42], ...r.list(6, -99, 99).map((v) => [v])].map(([v]) => ({ sand: [v, _, _, _], goal: { 4: v } })),
    size: 2,
    cycles: 2,
    small: `lw x5, 0(x0)   # read the number at 0 into shell x5
sw x5, 4(x0)   # write x5 at 4`,
    hints: ["Two instructions are enough: one to read, one to write.", "Read with `lw x5, 0(x0)`. The 0 in front of the brackets is the address."],
    cpp: `sand[1] = sand[0];`,
    after: "Only loads and stores touch memory. Everything else in RISC-V happens between registers, which are the shells.",
    rv: "The address is register + constant, so the ALU works it out. You don't need a separate adder for it."
  },
  {
    id: "swap",
    name: "Swap",
    friend: "rakko",
    cells: 4,
    news: [],
    goal: "Swap the numbers at 0 and 4.",
    lesson: "Writing on the sand wipes out what was there. The crab carries many shells, `x5`, `x6` and so on, so he can hold more than one number at a time.",
    beaches: (r) => [[17, 64], ...Array.from({ length: 6 }, () => r.list(2, -99, 99))].map(([a, b]) => ({ sand: [a, b, _, _], goal: { 0: b, 4: a } })),
    size: 4,
    cycles: 4,
    small: `lw x5, 0(x0)   # hold the first number
lw x6, 4(x0)   # and the second, before writing anything
sw x6, 0(x0)
sw x5, 4(x0)`,
    hints: ["Pick up both numbers before you write either one.", "Use a different shell for each: `x5` for one, `x6` for the other."],
    cpp: `int a = sand[0], b = sand[1];
sand[0] = b;
sand[1] = a;`,
    after: "std::swap does the same thing. It needs a third place to keep a value while it overwrites the first.",
    rv: "Your register file needs two read ports and one write port, because an instruction can read two registers and write a third."
  },
  {
    id: "nothing",
    name: "From nothing",
    friend: "kurage",
    cells: 4,
    news: ["addi"],
    goal: "Write 1, 2 and 3 at 0, 4 and 8.",
    lesson: "`addi` adds a constant to a shell. The shell `x0` is always 0, whatever you do to it, so `addi x5, x0, 1` puts a plain 1 in `x5`.",
    beaches: () => [{ sand: [_, _, _, _], goal: { 0: 1, 4: 2, 8: 3 } }],
    size: 6,
    cycles: 6,
    small: `addi x5, x0, 1   # 0 + 1
sw   x5, 0(x0)
addi x5, x5, 1   # one more
sw   x5, 4(x0)
addi x5, x5, 1
sw   x5, 8(x0)`,
    hints: ["Start with `addi x5, x0, 1`, which means x5 = 0 + 1.", "A shell can add to itself: `addi x5, x5, 1` makes it one bigger."],
    cpp: `int n = 1;
sand[0] = n;
n = n + 1;
sand[1] = n;   // and once more`,
    after: "A register that is always zero saves instructions. Copying, clearing and loading constants are all just addi.",
    rv: "x0 is two small rules in Verilog: reading register 0 gives 0, and writing to it does nothing."
  },
  {
    id: "sum",
    name: "Sum and difference",
    friend: "hitode",
    cells: 4,
    news: ["add", "sub"],
    brief: "Write the sum at 8, and the difference at 12.",
    goal: "Write the sum of the first two numbers at 8. At 12, write the first minus the second.",
    lesson: "`add` and `sub` work on two shells and put the answer in a third. The answer comes first: `sub x7, x5, x6` means x7 = x5 − x6.",
    beaches: (r) => [[30, 12], [5, 5], [3, 40], ...Array.from({ length: 6 }, () => r.list(2, -99, 99))].map(([a, b]) => ({ sand: [a, b, _, _], goal: { 8: a + b, 12: a - b } })),
    size: 6,
    cycles: 6,
    small: `lw  x5, 0(x0)
lw  x6, 4(x0)
add x7, x5, x6   # the sum
sw  x7, 8(x0)
sub x7, x5, x6   # the difference
sw  x7, 12(x0)`,
    hints: ["Read both numbers first. You need each of them twice.", "Don't put the sum back in `x5` or `x6`, or you lose a number you still need."],
    cpp: `sand[2] = sand[0] + sand[1];
sand[3] = sand[0] - sand[1];`,
    after: "If the first number is smaller, the answer is negative. The same 32 wires carry it, in two's complement.",
    rv: "add and sub differ in a single bit of the instruction: bit 30. Your decoder passes that bit to the ALU."
  },
  {
    id: "map",
    name: "Treasure map",
    friend: "kame",
    cells: 8,
    news: [],
    goal: "The number at 0 is an address. Go there, and copy what you find to 4.",
    lesson: "The shell in brackets is where the crab starts from. With `lw x6, 0(x5)` he looks inside `x5`, walks to that address, and reads what is there.",
    beaches: (r) => [20, 8, 28, 12, 24, 16, 28, 20].map((at, n) => {
      const s = n ? r.list(8, 1, 99) : [0, 0, 35, 81, 6, 77, 52, 19];
      s[0] = at;
      const v = s[at / 4];
      s[1] = _;
      return { sand: s, goal: { 4: v } };
    }),
    size: 3,
    cycles: 3,
    small: `lw x5, 0(x0)   # x5 = the address on the map
lw x6, 0(x5)   # go there and read
sw x6, 4(x0)`,
    hints: ["The address changes from beach to beach, so you can't type it in. You have to read it.", "First `lw x5, 0(x0)`. Now x5 is the address, and `0(x5)` is the treasure."],
    cpp: `int* p = map;   // an address
found = *p;     // go there and look`,
    after: "That is a pointer. In C++, p is the shell with an address in it, and *p is the walk to that address.",
    rv: "A load is the longest path in a single-cycle CPU: program memory, registers, ALU, data memory, and back to a register. It decides how fast your clock can run."
  },
  {
    id: "loop",
    name: "Round and round",
    friend: "hebi",
    cells: 8,
    news: ["bne"],
    goal: "Write the number at 0 in every spot.",
    lesson: "`bne` jumps to another line if two shells are not equal. Jump backwards and you have a loop. Put an address in a shell and change it by 4 each time, and the crab walks along the beach.",
    beaches: (r) => [7, ...r.list(5, -99, 99)].map((v) => ({ sand: [v, _, _, _, _, _, _, _], goal: row(Array(8).fill(v)) })),
    size: 5,
    cycles: 8,
    small: `    lw   x5, 0(x0)
    addi x6, x0, 28    # start at the last spot
A:  sw   x5, 0(x6)
    addi x6, x6, -4    # one spot to the left
    bne  x6, x0, A     # until we reach 0`,
    quick: `lw x5, 0(x0)
sw x5, 4(x0)
sw x5, 8(x0)
sw x5, 12(x0)
sw x5, 16(x0)
sw x5, 20(x0)
sw x5, 24(x0)
sw x5, 28(x0)`,
    hints: ["Keep the address in a shell, such as `x6`. Then `sw x5, 0(x6)` writes wherever x6 points.", "Start at 28 and go down by 4. When x6 gets to 0 you're done, and `x0` is handy to compare with.", "Small and fast need two different programs here. A loop is short, but spends time on counting and jumping."],
    cpp: `for (int* p = sand + 7; p != sand; p--)
    *p = sand[0];`,
    after: "Eight plain steps beat the loop on speed, and the loop wins on size. Compilers make that trade too. It's called loop unrolling.",
    rv: "A taken branch needs PC + offset while the ALU is busy comparing. That's why there is a second adder next to the PC."
  },
  {
    id: "walk",
    name: "Walk the beach",
    friend: "inu",
    cells: 8,
    news: [],
    goal: "Add up the numbers from 0 to 24. Write the total at 28.",
    lesson: "Three shells do the work: one for the address, one for the number you just read, and one for the total so far. All shells start at 0.",
    beaches: (r) => [[3, 1, 4, 1, 5, 9, 2], [6, 0, 7, 0, 8, 1, 2], ...Array.from({ length: 6 }, () => r.list(7, -50, 99))].map((s) => ({ sand: [...s, _], goal: { 28: s.reduce((a, b) => a + b) } })),
    size: 6,
    cycles: 14,
    small: `    addi x6, x0, 28
A:  lw   x7, -4(x6)    # the spot just left of x6
    add  x5, x5, x7    # total so far
    addi x6, x6, -4
    bne  x6, x0, A
    sw   x5, 28(x0)`,
    quick: `lw  x5, 0(x0)
lw  x6, 4(x0)
add x5, x5, x6
lw  x6, 8(x0)
add x5, x5, x6
lw  x6, 12(x0)
add x5, x5, x6
lw  x6, 16(x0)
add x5, x5, x6
lw  x6, 20(x0)
add x5, x5, x6
lw  x6, 24(x0)
add x5, x5, x6
sw  x5, 28(x0)`,
    hints: ["Inside the loop: read a number, add it to the total, move the address, jump back.", "Write the total once, after the loop has finished.", "Count down to 0 to save an instruction. The offset can help: `-4(x6)` is the spot just before x6."],
    cpp: `int total = 0;
for (int i = 0; i < 7; i++)
    total += sand[i];`,
    after: "sand[i] and *(sand + i) are the same thing. The compiler multiplies i by 4 for you, because an int is 4 bytes.",
    rv: "Registers start at 0 here, but your FPGA's might not after a reset. Test programs should set every register before using it, and the ones this app exports do."
  },
  {
    id: "bigger",
    name: "The bigger one",
    friend: "kujira",
    cells: 4,
    news: ["blt", "bge", "beq"],
    goal: "Write the bigger of the two numbers at 8.",
    lesson: "Branches are how a program decides. `bge x5, x6` jumps if x5 is greater or equal, `blt` if it's less, and `beq` if they're the same. If the answer is no, the crab carries on with the next line.",
    beaches: (r) => [[31, 58], [90, 12], [44, 44], [-5, 3], [-20, -7], ...Array.from({ length: 5 }, () => r.list(2, -99, 99))].map(([a, b]) => ({ sand: [a, b, _, _], goal: { 8: Math.max(a, b) } })),
    size: 5,
    cycles: 5,
    small: `    lw  x5, 0(x0)
    lw  x6, 4(x0)
    bge x5, x6, A     # x5 already the bigger one? skip a line
    add x5, x6, x0    # no: copy x6 into x5
A:  sw  x5, 8(x0)`,
    hints: ["You only need one `sw`. Make sure the bigger number is in the right shell before you get there.", "Use a branch to jump over one line: the line that copies x6 into x5."],
    cpp: `if (a < b)
    a = b;
sand[2] = a;`,
    after: "An if in C++ becomes a branch that skips the body when the condition is false. The test is written the other way round.",
    rv: "blt treats the numbers as signed and bltu as unsigned. The wires are the same, only the top bit is read differently."
  },
  {
    id: "tide",
    name: "High tide",
    friend: "iruka",
    cells: 8,
    news: [],
    goal: "Find the highest number from 0 to 24. Write it at 28.",
    lesson: "Put the last two ideas together. Walk along the row, and whenever you meet a number higher than the best so far, remember it instead.",
    beaches: (r) => [[12, 45, 7, 83, 29, 61, 38], [90, 1, 2, 3, 4, 5, 6], [1, 2, 3, 4, 5, 6, 91], [4, 0, 9, 0, 30, 2, 8], ...Array.from({ length: 6 }, () => r.list(7, 1, 99))].map((s) => ({ sand: [...s, _], goal: { 28: Math.max(...s) } })),
    size: 7,
    cycles: 16,
    small: `    addi x6, x0, 28
A:  lw   x7, -4(x6)
    bge  x5, x7, B     # not higher? skip the next line
    add  x5, x7, x0    # new highest
B:  addi x6, x6, -4
    bne  x6, x0, A
    sw   x5, 28(x0)`,
    quick: `    lw  x5, 0(x0)
    lw  x6, 4(x0)
    bge x5, x6, A
    add x5, x6, x0
A:  lw  x6, 8(x0)
    bge x5, x6, B
    add x5, x6, x0
B:  lw  x6, 12(x0)
    bge x5, x6, C
    add x5, x6, x0
C:  lw  x6, 16(x0)
    bge x5, x6, D
    add x5, x6, x0
D:  lw  x6, 20(x0)
    bge x5, x6, E
    add x5, x6, x0
E:  lw  x6, 24(x0)
    bge x5, x6, F
    add x5, x6, x0
F:  sw  x5, 28(x0)`,
    hints: ['Take the loop from "Walk the beach" and replace the `add` with the choice from "The bigger one".', "The branch that skips a line should land on the line that moves the address."],
    cpp: `int best = 0;
for (int i = 0; i < 7; i++)
    if (sand[i] > best) best = sand[i];`,
    after: "You made one pass over the row, however the numbers were arranged. That's as good as it gets: every number has to be looked at once.",
    rv: "Loops jump all the time. A pipelined CPU loses a cycle or two on many of those jumps, and a single-cycle CPU loses none."
  },
  {
    id: "bugs",
    name: "Bug hunt",
    friend: "kabutomushi",
    cells: 8,
    news: ["jal"],
    brief: "This program should count the numbers before the first 0, but it has two bugs.",
    goal: "This program should count the numbers before the first 0, and write the count at 28. It has two bugs. Find and fix them.",
    lesson: "`jal x0` always jumps, with no question asked. Here it closes a loop that has its exit at the top. Run the program first and watch where it goes wrong.",
    beaches: (r) => [[8, 3, 5, 9, 0, 4, 1], [7, 0, 0, 0, 0, 0, 0], [0, 5, 5, 5, 0, 5, 5], [1, 2, 3, 4, 5, 6, 0], ...[2, 3, 5].map((k) => {
      const s = r.list(7, 1, 99);
      s[k] = 0;
      return s;
    })].map((s) => ({ sand: [...s, _], goal: { 28: s.indexOf(0) } })),
    start: `A:  lw   x5, 0(x6)
    beq  x5, x0, B
    addi x7, x7, 1
    addi x6, x6, 1
    jal  x0, A
B:  sw   x5, 28(x0)`,
    size: 6,
    cycles: 23,
    small: `A:  lw   x5, 0(x6)
    beq  x5, x0, B     # found the 0
    addi x7, x7, 1     # one more number
    addi x6, x6, 4     # bug 1: the next number is 4 bytes on, not 1
    jal  x0, A
B:  sw   x7, 28(x0)    # bug 2: the count is in x7`,
    hints: ["The crab complains in the second round. What address is he trying to read, and what should it be?", "After that, the answer is always 0. Which shell holds the count, and which one gets written?"],
    cpp: `int count = 0;
while (sand[count] != 0)
    count++;`,
    after: "Adding 1 to an address moves one byte, not one number. In C++, p++ on an int* adds 4 for you, which hides this until you write assembly.",
    rv: "Real CPUs can raise an error for a misaligned address. Yours can ignore the lowest two bits, as long as your programs never use them."
  },
  {
    id: "backwards",
    name: "Backwards",
    friend: "ebi",
    cells: 8,
    news: ["bltu", "bgeu"],
    goal: "Turn the row around, so the last number comes first.",
    lesson: "Use two addresses, one at each end. Swap what they point at, then move them towards each other until they meet. `bltu` compares shells as unsigned numbers, which is what addresses are.",
    beaches: (r) => [[1, 2, 3, 4, 5, 6, 7, 8], ...Array.from({ length: 5 }, () => r.list(8, -99, 99))].map((s) => ({ sand: s, goal: row([...s].reverse()) })),
    size: 8,
    cycles: 16,
    small: `    addi x6, x0, 28    # the right end (x5 = 0 is the left end)
A:  lw   x7, 0(x5)
    lw   x8, 0(x6)
    sw   x8, 0(x5)
    sw   x7, 0(x6)
    addi x5, x5, 4
    addi x6, x6, -4
    bltu x5, x6, A     # until they cross`,
    quick: `lw x5, 0(x0)
lw x6, 28(x0)
sw x6, 0(x0)
sw x5, 28(x0)
lw x5, 4(x0)
lw x6, 24(x0)
sw x6, 4(x0)
sw x5, 24(x0)
lw x5, 8(x0)
lw x6, 20(x0)
sw x6, 8(x0)
sw x5, 20(x0)
lw x5, 12(x0)
lw x6, 16(x0)
sw x6, 12(x0)
sw x5, 16(x0)`,
    hints: ['You solved "Swap" with fixed addresses. Do the same, but with an address in a shell for each side.', "Go round while the left address is still below the right one."],
    cpp: `for (int *l = sand, *r = sand + 7; l < r; l++, r--)
    std::swap(*l, *r);`,
    after: "If you go one round too many, you swap the middle pair back again. Off-by-one mistakes like that are easiest to see when you can step through.",
    rv: 'All six branches share one comparator. It only has to answer "equal?" and "less?", and one bit of funct3 flips the answer.'
  },
  {
    id: "ten",
    name: "Times ten",
    friend: "ika",
    cells: 4,
    news: ["slli"],
    goal: "Write ten times the number at 0 in the spot at 4.",
    lesson: "RV32I has no multiply. But `slli` slides all the bits to the left, and each place doubles the number: 1 place is ×2, 2 places ×4, 3 places ×8.",
    beaches: (r) => [6, 0, -7, 123, ...r.list(5, -9999, 9999)].map((v) => ({ sand: [v, _, _, _], goal: { 4: v * 10 } })),
    size: 5,
    cycles: 5,
    small: `lw   x5, 0(x0)
slli x6, x5, 2     # x6 = 4 times
add  x5, x5, x6    # x5 = 5 times
slli x5, x5, 1     # x5 = 10 times
sw   x5, 4(x0)`,
    hints: ["Ten is 8 + 2. Both of those are one shift away.", "There's a second way: make 5 times first, then double it."],
    cpp: `sand[1] = (n << 3) + (n << 1);   // n * 10`,
    after: "Compilers do this for you. Write n * 10 for a chip with no multiplier and you get these same shifts.",
    rv: "A shift by a constant costs no gates at all, only wires. For slli the amount can change, so you need a barrel shifter: 5 layers of multiplexers."
  },
  {
    id: "odd",
    name: "Odd ones",
    friend: "hirame",
    cells: 8,
    news: ["andi", "ori", "xori", "and", "or", "xor"],
    goal: "Count the odd numbers from 0 to 24. Write the count at 28.",
    lesson: "In binary, a number is odd when its last bit is 1. `andi x7, x7, 1` keeps that bit and clears all the others, so you get 1 for odd and 0 for even.",
    beaches: (r) => [[7, 12, 5, 8, 31, 40, 3], [2, 4, 6, 8, 10, 12, 14], [1, 3, 5, 7, 9, 11, 13], [3, 0, 5, 0, 7, 8, 9], ...Array.from({ length: 6 }, () => r.list(7, 1, 99))].map((s) => ({ sand: [...s, _], goal: { 28: s.filter((v) => v & 1).length } })),
    size: 7,
    cycles: 21,
    small: `    addi x6, x0, 28
A:  lw   x7, -4(x6)
    andi x7, x7, 1     # 1 if odd, 0 if even
    add  x5, x5, x7    # so just add it
    addi x6, x6, -4
    bne  x6, x0, A
    sw   x5, 28(x0)`,
    quick: `lw   x5, 0(x0)
andi x5, x5, 1
lw   x6, 4(x0)
andi x6, x6, 1
add  x5, x5, x6
lw   x6, 8(x0)
andi x6, x6, 1
add  x5, x5, x6
lw   x6, 12(x0)
andi x6, x6, 1
add  x5, x5, x6
lw   x6, 16(x0)
andi x6, x6, 1
add  x5, x5, x6
lw   x6, 20(x0)
andi x6, x6, 1
add  x5, x5, x6
lw   x6, 24(x0)
andi x6, x6, 1
add  x5, x5, x6
sw   x5, 28(x0)`,
    hints: ["You don't need a branch. The result of `andi` is already 1 or 0, so add it to the count."],
    cpp: `for (int i = 0; i < 7; i++)
    count += sand[i] & 1;`,
    after: "Turning a decision into arithmetic is a useful trick. There's no jump, so every round takes the same time.",
    rv: "and, or and xor are the cheapest part of an ALU: 32 gates each, side by side, with no carry to wait for."
  },
  {
    id: "multiply",
    name: "Multiply",
    friend: "nezumi",
    cells: 4,
    news: ["srli", "srai", "sll", "srl", "sra"],
    limit: 400,
    brief: "Multiply the numbers at 0 and 4. Adding over and over takes too long.",
    goal: "Multiply the numbers at 0 and 4. Write the answer at 8. Some beaches have big numbers, so adding over and over takes too long.",
    lesson: "Do it like on paper, but in binary. For each bit of the second number that is 1, add the first number, shifted to match. `srli` slides bits to the right, so the next bit is always at the end.",
    beaches: (r) => [[13, 11], [0, 9], [9, 0], [1, 1], [3e3, 4095], [7, 2048], [4095, 1], ...Array.from({ length: 5 }, () => r.list(2, 0, 4095))].map(([a, b]) => ({ sand: [a, b, _, _], goal: { 8: a * b } })),
    size: 9,
    cycles: 26,
    small: `    lw   x5, 0(x0)
    lw   x6, 4(x0)
A:  andi x7, x6, 1     # is the last bit of x6 a 1?
    beq  x7, x0, B
    add  x8, x8, x5    # yes: add x5
B:  slli x5, x5, 1     # x5 counts double next time
    srli x6, x6, 1     # on to the next bit
    bne  x6, x0, A
    sw   x8, 8(x0)`,
    hints: ["Look at the last bit with `andi`. If it's 1, add the first number to the total.", "Then double the first number, halve the second, and go round until the second is 0."],
    cpp: `for (; b != 0; b >>= 1, a <<= 1)
    if (b & 1) total += a;`,
    after: 'In Japanese, growing by multiplying is called ねずみ算, "mouse arithmetic". Here the first number doubles every round, so multiplying by 4095 takes 12 rounds and not 4095.',
    rv: "A hardware multiplier does all these rounds at once: a row of AND gates and an adder for each bit. That's why it takes so much space, and why your Tang Nano has ready-made ones."
  },
  {
    id: "bottle",
    name: "Message in a bottle",
    friend: "kamome",
    cells: 16,
    unit: 1,
    news: ["lbu", "lb", "sb", "lhu", "lh", "sh"],
    term: true,
    brief: "Print the message on the terminal, one byte at a time.",
    goal: "Print the message on the terminal, one byte at a time. Stop at the 0, and don't print it.",
    lesson: `Letters are small numbers, one byte each, so these addresses go up by 1. \`lbu\` reads one byte. The terminal lives at address ${TERM}: whatever you write there with \`sb\` appears on screen.`,
    beaches: () => ["こんにちは", "Hi!", "A", "CrabRV", "しお", "3.14159"].map((t) => ({ bytes: bytes(t), goal: { text: t } })),
    size: 5,
    cycles: 61,
    small: `A:  lbu  x5, 0(x6)
    beq  x5, x0, B      # the message ends here
    sb   x5, 256(x0)    # print it
    addi x6, x6, 1      # next byte
    jal  x0, A
B:`,
    quick: `    lbu  x5, 0(x0)
A:  sb   x5, 256(x0)
    addi x6, x6, 1
    lbu  x5, 0(x6)
    bne  x5, x0, A`,
    hints: [`It's the loop from "Bug hunt" again, with the exit at the top.`, "Bytes sit next to each other, so the address goes up by 1 and not 4.", "To make it faster, check at the bottom of the loop. Then each round needs one jump and not two."],
    cpp: `while (*p != 0)
    std::cout << *p++;`,
    after: "You never told the crab about Japanese. He copied 15 bytes, and the terminal read them as five kana, three bytes each. That's UTF-8.",
    rv: "To write a single byte, your data memory needs four write-enable wires, one for each byte of the word."
  },
  {
    id: "shout",
    name: "Shout",
    friend: "ahiru",
    cells: 16,
    unit: 1,
    news: ["slt", "slti", "sltu", "sltiu"],
    term: true,
    brief: "Print the text in capital letters. Only a to z change.",
    goal: "Print the text in capital letters. Only a to z change. Leave everything else as it is.",
    lesson: "Small letters are the numbers 97 (a) to 122 (z). The capitals are exactly 32 lower: 65 (A) to 90 (Z).",
    beaches: () => ["kani desu!", "CRAB", "a{z}`", "Kyoto 2026", "[az]", "ok"].map((t) => ({ bytes: bytes(t), goal: { text: t.replace(/[a-z]/g, (c) => c.toUpperCase()) } })),
    size: 9,
    cycles: 69,
    small: `A:  lbu   x5, 0(x6)
    beq   x5, x0, B
    addi  x7, x5, -97
    sltiu x7, x7, 26     # 1 if x5 is a to z, and 0 if not
    slli  x7, x7, 5      # so this is 32 or 0
    sub   x5, x5, x7
    sb    x5, 256(x0)
    addi  x6, x6, 1
    jal   x0, A
B:`,
    quick: `    lbu  x5, 0(x0)
    addi x8, x0, 97
    addi x9, x0, 122
A:  blt  x5, x8, B
    blt  x9, x5, B
    addi x5, x5, -32
B:  sb   x5, 256(x0)
    addi x6, x6, 1
    lbu  x5, 0(x6)
    bne  x5, x0, A`,
    hints: [`Start from "Message in a bottle". Between reading and printing, take away 32 if it's a small letter.`, "Two branches can skip that step: one if the number is below 97, one if it's above 122.", "For the small target, one test can check both ends. Take away 97 first. Anything that was below 97 becomes a huge unsigned number, so `sltiu` with 26 says no."],
    cpp: `if (c >= 'a' && c <= 'z')
    c -= 32;`,
    after: "Subtract first, then do one unsigned comparison: that's how compilers write c >= 'a' && c <= 'z'.",
    rv: "slt puts the comparator's answer in a register instead of using it to jump. It's the same hardware as the branches."
  },
  {
    id: "lanterns",
    name: "Lanterns",
    friend: "hotaru",
    cells: 4,
    unit: 1,
    news: [],
    lamps: true,
    brief: "Light 8 rows of lanterns. Each row is worked out from the one above it.",
    goal: "Light the 8 rows. The byte at 0 is the first row. Each new row is the row above, XORed with itself moved one lantern left.",
    lesson: `The lantern panel is at address ${LAMPS}, one byte for each row. Every bit is a lantern, and 1 means lit. \`xor\` gives 1 where two bits are different.`,
    beaches: () => [1, 3, 5, 129, 17, 36].map((v) => {
      const rows = [v];
      while (rows.length < 8) {
        const p = rows[rows.length - 1];
        rows.push((p ^ p << 1) & 255);
      }
      return { bytes: [v, 0, 0, 0], goal: { lamps: rows } };
    }),
    size: 7,
    cycles: 23,
    small: `    lbu  x5, 0(x0)
    addi x6, x0, -8
A:  sb   x5, 520(x6)    # 520 - 8 is 512, the first row
    slli x7, x5, 1      # moved one lantern left
    xor  x5, x5, x7
    addi x6, x6, 1
    bne  x6, x0, A`,
    quick: `lbu  x5, 0(x0)
sb   x5, 512(x0)
slli x6, x5, 1
xor  x5, x5, x6
sb   x5, 513(x0)
slli x6, x5, 1
xor  x5, x5, x6
sb   x5, 514(x0)
slli x6, x5, 1
xor  x5, x5, x6
sb   x5, 515(x0)
slli x6, x5, 1
xor  x5, x5, x6
sb   x5, 516(x0)
slli x6, x5, 1
xor  x5, x5, x6
sb   x5, 517(x0)
slli x6, x5, 1
xor  x5, x5, x6
sb   x5, 518(x0)
slli x6, x5, 1
xor  x5, x5, x6
sb   x5, 519(x0)`,
    hints: ["In each round: write the row, make a copy moved left with `slli`, and `xor` the two.", "To stop after 8 rows without an extra shell, count from −8 up to 0 and write to `520(x6)`."],
    cpp: `for (int i = 0; i < 8; i++) {
    lamps[i] = row;
    row ^= row << 1;
}`,
    after: "That picture is Pascal's triangle, with odd numbers lit and even numbers dark. Keep going and it becomes a fractal, the Sierpinski triangle.",
    rv: "This is memory-mapped I/O. Writing to an address changes the lights, and CrabRV can drive its LEDs and display the same way."
  },
  {
    id: "secret",
    name: "Secret note",
    friend: "tanuki",
    cells: 24,
    unit: 1,
    news: [],
    term: true,
    brief: "Print a secret note. Every letter was XORed with the key at 0.",
    goal: "The byte at 0 is the key. The note starts at 4, and every letter was XORed with the key. Print the real letters, and stop when one comes out as 0.",
    lesson: "XOR undoes itself: hide a letter with a key, then XOR with the same key again, and you get the letter back.",
    beaches: () => [["わかりません", 90], ["ok", 17], ["XOR!", 32], ["かに", 255], ["5 Jan", 7]].map(([t, k]) => ({ bytes: [k, 0, 0, 0, ...bytes(t).map((b) => b ^ k)], goal: { text: t } })),
    size: 7,
    cycles: 92,
    small: `    lbu  x7, 0(x0)      # the key
A:  lbu  x5, 4(x6)
    beq  x5, x7, B      # same as the key: this would come out as 0
    xor  x5, x5, x7
    sb   x5, 256(x0)
    addi x6, x6, 1
    jal  x0, A
B:`,
    quick: `    lbu  x7, 0(x0)
    lbu  x5, 4(x0)
A:  xor  x5, x5, x7
    sb   x5, 256(x0)
    addi x6, x6, 1
    lbu  x5, 4(x6)
    bne  x5, x7, A`,
    hints: ["Read the key once, before the loop, and keep it in a shell.", "A byte that equals the key comes out as 0, so you can compare with the key instead of doing the XOR first."],
    cpp: `for (; *p != key; p++)
    std::cout << char(*p ^ key);`,
    after: `わかりません, wakarimasen: "I don't understand". It starts with わ, not は. It's a good one to know in Kyoto.`,
    rv: "XOR is also how your ALU can turn add into sub: flip every bit of the second number, and add 1."
  },
  {
    id: "digits",
    name: "Say the number",
    friend: "tako",
    cells: 4,
    news: [],
    term: true,
    brief: "Print the number at 0 in ordinary digits.",
    goal: "Print the number at 0 in ordinary digits. It's between 0 and 99. Don't print a 0 in front.",
    lesson: "The terminal wants letters, not numbers. The digit 0 is letter 48, 1 is 49, and so on up to 9. To split off the tens, take away 10 until you can't, and count how often you did.",
    beaches: (r) => [57, 0, 9, 10, 99, 40, 7, ...r.list(4, 10, 99)].map((v) => ({ sand: [v, _, _, _], goal: { text: String(v) } })),
    size: 10,
    cycles: 22,
    small: `    lw   x5, 0(x0)
    addi x7, x0, 48     # the letter 0
    addi x6, x0, 10
    blt  x5, x6, B      # no tens: skip the first digit
A:  addi x5, x5, -10
    addi x7, x7, 1      # one more ten
    bge  x5, x6, A
    sb   x7, 256(x0)
B:  addi x5, x5, 48     # make the rest a letter too
    sb   x5, 256(x0)`,
    hints: ["Loop: while the number is 10 or more, take away 10 and add 1 to the tens.", "Add 48 to a digit before you print it.", "If there are no tens, skip the first digit. For 0 you still have to print one 0."],
    cpp: `int tens = 0;
while (n >= 10) { n -= 10; tens++; }
if (tens) std::cout << char('0' + tens);
std::cout << char('0' + n);`,
    after: "std::cout << n hides all of this. Somewhere inside, it splits the number into digits and adds '0' to each one.",
    rv: "You'll want this routine early. Once CrabRV can print a number, you can debug it from its own terminal."
  },
  {
    id: "waves",
    name: "Calm the waves",
    friend: "manbou",
    cells: 8,
    news: [],
    wave: true,
    brief: "Calm the sea, by smoothing out the numbers one after the other.",
    goal: "Calm the sea. Keep a calm value y, starting at 0. For each number x, do y = y + (x − y) ÷ 4, rounded down, and write y over x.",
    lesson: "`srai` shifts right and keeps the sign, so shifting by 2 divides by 4 and rounds down, even below zero. `srli` would turn a negative number into a huge positive one.",
    beaches: (r) => [[40, -36, 44, -40, 36, -44, 40, -36], ...Array.from({ length: 6 }, () => r.list(8, -99, 99))].map((s) => {
      let y = 0;
      return { sand: s, goal: row(s.map((x) => y += x - y >> 2)) };
    }),
    size: 8,
    cycles: 38,
    small: `    addi x6, x0, -32
A:  lw   x5, 32(x6)     # x
    sub  x5, x5, x7     # x - y
    srai x5, x5, 2      # a quarter of it, keeping the sign
    add  x7, x7, x5     # the new y
    sw   x7, 32(x6)
    addi x6, x6, 4
    bne  x6, x0, A`,
    quick: `lw   x5, 0(x0)
srai x7, x5, 2
sw   x7, 0(x0)
lw   x5, 4(x0)
sub  x5, x5, x7
srai x5, x5, 2
add  x7, x7, x5
sw   x7, 4(x0)
lw   x5, 8(x0)
sub  x5, x5, x7
srai x5, x5, 2
add  x7, x7, x5
sw   x7, 8(x0)
lw   x5, 12(x0)
sub  x5, x5, x7
srai x5, x5, 2
add  x7, x7, x5
sw   x7, 12(x0)
lw   x5, 16(x0)
sub  x5, x5, x7
srai x5, x5, 2
add  x7, x7, x5
sw   x7, 16(x0)
lw   x5, 20(x0)
sub  x5, x5, x7
srai x5, x5, 2
add  x7, x7, x5
sw   x7, 20(x0)
lw   x5, 24(x0)
sub  x5, x5, x7
srai x5, x5, 2
add  x7, x7, x5
sw   x7, 24(x0)
lw   x5, 28(x0)
sub  x5, x5, x7
srai x5, x5, 2
add  x7, x7, x5
sw   x7, 28(x0)`,
    hints: ["Keep y in a shell of its own. It has to survive from one round to the next.", "In each round: read x, take away y, `srai` by 2, add that to y, and write y."],
    cpp: `for (int& x : sand)
    x = y += (x - y) >> 2;`,
    after: "You know this one: y[n] = ¾ y[n−1] + ¼ x[n]. It's a digital low-pass filter with its pole at z = ¾, inside the unit circle, so it's stable.",
    rv: "srai and srli differ in bit 30, like sub and add. The bit decides what moves in from the left: copies of the sign, or zeros."
  },
  {
    id: "sort",
    name: "Sort the beach",
    friend: "tsuru",
    cells: 8,
    news: [],
    limit: 4e3,
    goal: "Put the numbers in order, with the smallest at 0.",
    lesson: "Compare two neighbours. If they're the wrong way round, swap them. Do that along the whole row, again and again, and the big numbers drift to the right. Listen while it runs: every number has its own note.",
    beaches: (r) => [[52, 17, 88, 5, 71, 34, 96, 23], [8, 7, 6, 5, 4, 3, 2, 1], [1, 2, 3, 4, 5, 6, 7, 8], [5, 5, 1, 5, 1, 1, 5, 1], [3, -4, 0, -99, 12, -4, 7, -1], ...Array.from({ length: 6 }, () => r.list(8, -99, 99))].map((s) => ({ sand: s, goal: row([...s].sort((a, b) => a - b)) })),
    size: 9,
    cycles: 112,
    small: `    addi x9, x0, 28
A:  lw   x5, 0(x6)
    lw   x7, 4(x6)
    addi x6, x6, 4
    bge  x7, x5, B      # in order: carry on
    sw   x5, 0(x6)      # swap them
    sw   x7, -4(x6)
    addi x6, x0, 0      # and start again from the left
B:  bne  x6, x9, A`,
    quick: `    addi x9, x0, 32
    addi x8, x0, 4
A:  lw   x5, 0(x8)
    add  x6, x8, x0
B:  lw   x7, -4(x6)
    bge  x5, x7, C
    sw   x7, 0(x6)
    addi x6, x6, -4
    bne  x6, x0, B
C:  sw   x5, 0(x6)
    addi x8, x8, 4
    bne  x8, x9, A`,
    hints: ["Start with one pass: compare the spots at 0 and 4, then 4 and 8, and so on up to 24 and 28. Swap where needed.", "One pass moves the biggest number to the end. Seven passes sort any row of eight.", "There's a very short way: whenever you swap, go back to the start of the row.", "There's a faster way, the one you use for playing cards: take the next number, slide the bigger ones to the right, and put it in the gap."],
    cpp: `for (int end = 7; end > 0; end--)
    for (int i = 0; i < end; i++)
        if (sand[i] > sand[i + 1])
            std::swap(sand[i], sand[i + 1]);`,
    after: "Swapping neighbours until everything is in order is called bubble sort. It takes about n² steps. std::sort needs about n log n, which hardly matters for 8 numbers and matters a lot for 8 million.",
    rv: "Sorting uses loads, stores, branches and adds, all mixed together. If your CPU can sort, most of it works."
  },
  {
    id: "phone",
    name: "Phone a friend",
    friend: "hato",
    cells: 6,
    news: ["jalr"],
    limit: 3e3,
    brief: "Use the helper on all six numbers, and write down what it gives back.",
    goal: "The helper at the top counts the 1 bits in x10, and gives you the count back in x10. Use it on all six numbers, and write each count over its number.",
    lesson: "`jal x1` jumps to the helper and leaves a note in `x1`: the address of your next line. The helper's last line, `jalr x0, 0(x1)`, follows that note back.",
    locked: `    jal  x0, main
ones:
    addi x5, x0, 0
count:
    andi x6, x10, 1
    add  x5, x5, x6
    srli x10, x10, 1
    bne  x10, x0, count
    add  x10, x5, x0
    jalr x0, 0(x1)
main:`,
    parts: [{ from: 0, to: 0, name: "Skip to your part" }, { from: 1, to: 7, name: "ones", note: "counts the 1 bits in x10" }],
    beaches: (r) => [[7, 255, 1, 1023, 6, 96], [0, 1, 2, 3, 4, 5], ...Array.from({ length: 5 }, () => r.list(6, 0, 4095))].map((s) => ({ sand: s, goal: row(s.map((v) => v.toString(2).replace(/0/g, "").length)) })),
    size: 6,
    cycles: 165,
    small: `    addi x8, x0, 20
A:  lw   x10, 0(x8)
    jal  x1, ones       # call the helper
    sw   x10, 0(x8)     # x10 is now the count
    addi x8, x8, -4
    bge  x8, x0, A`,
    quick: `lw  x10, 0(x0)
jal x1, ones
sw  x10, 0(x0)
lw  x10, 4(x0)
jal x1, ones
sw  x10, 4(x0)
lw  x10, 8(x0)
jal x1, ones
sw  x10, 8(x0)
lw  x10, 12(x0)
jal x1, ones
sw  x10, 12(x0)
lw  x10, 16(x0)
jal x1, ones
sw  x10, 16(x0)
lw  x10, 20(x0)
jal x1, ones
sw  x10, 20(x0)`,
    hints: ["For one number: `lw x10`, then `jal x1` to the helper, then `sw x10`.", "The helper uses x5 and x6 for itself, so anything you keep there gets lost. Keep your address in `x8`."],
    cpp: `for (int i = 5; i >= 0; i--)
    sand[i] = ones(sand[i]);`,
    after: "By agreement, x5 to x7 are temporary and any function may overwrite them, while x8 and x9 must be left as they were. x1 holds the way back. Every RISC-V compiler sticks to this.",
    rv: "jal and jalr write PC + 4 to a register. That makes PC + 4 the third input on your write-back multiplexer, next to the ALU and memory."
  },
  {
    id: "virtual",
    name: "Who are you?",
    friend: "fukurou",
    cells: 9,
    news: [],
    term: true,
    limit: 1500,
    brief: "Make every animal in the line speak, each in its own way.",
    goal: "The row from 0 to 12 is a line of animals. Each number points at that animal's table, and the table holds the address of its speak(). Make all of them speak in order, and stop at the 0.",
    lesson: "`jal` always jumps to the same place. `jalr x1, 0(x5)` jumps to whatever address is in `x5`, so the program can decide while it runs.",
    locked: `    jal  x0, main
cat:
    addi x5, x0, 0xe3
    sb   x5, 256(x0)
    addi x5, x0, 0x81
    sb   x5, 256(x0)
    addi x5, x0, 0xab
    sb   x5, 256(x0)
    addi x5, x0, 0xe3
    sb   x5, 256(x0)
    addi x5, x0, 0x82
    sb   x5, 256(x0)
    addi x5, x0, 0x83
    sb   x5, 256(x0)
    jalr x0, 0(x1)
dog:
    addi x5, x0, 0xe3
    sb   x5, 256(x0)
    addi x5, x0, 0x82
    sb   x5, 256(x0)
    addi x5, x0, 0x8f
    sb   x5, 256(x0)
    addi x5, x0, 0xe3
    sb   x5, 256(x0)
    addi x5, x0, 0x82
    sb   x5, 256(x0)
    addi x5, x0, 0x93
    sb   x5, 256(x0)
    jalr x0, 0(x1)
mouse:
    addi x5, x0, 0xe3
    sb   x5, 256(x0)
    addi x5, x0, 0x81
    sb   x5, 256(x0)
    addi x5, x0, 0xa1
    sb   x5, 256(x0)
    addi x5, x0, 0xe3
    sb   x5, 256(x0)
    addi x5, x0, 0x82
    sb   x5, 256(x0)
    addi x5, x0, 0x85
    sb   x5, 256(x0)
    jalr x0, 0(x1)
main:`,
    parts: [{ from: 0, to: 0, name: "Skip to your part" }, { from: 1, to: 13, name: "cat", note: "speak() prints にゃ" }, { from: 14, to: 26, name: "dog", note: "speak() prints わん" }, { from: 27, to: 39, name: "mouse", note: "speak() prints ちゅ" }],
    beaches: () => [[1, 0, 2, 1], [0, 0], [2, 1, 0], [1], [0, 1, 2, 0]].map((z) => {
      const s = [...z.map((k) => 20 + k * 4)];
      while (s.length < 5) s.push(0);
      return { sand: [...s, 4, 56, 108, _], code: [5, 6, 7], names: { 20: "cat", 24: "dog", 28: "mouse" }, goal: { text: z.map((k) => ["にゃ", "わん", "ちゅ"][k]).join("") } };
    }),
    size: 6,
    cycles: 74,
    small: `A:  lw   x6, 0(x8)      # this animal's table
    beq  x6, x0, B      # 0: no more animals
    lw   x6, 0(x6)      # the first entry in the table is speak()
    jalr x1, 0(x6)      # call it, whichever one it is
    addi x8, x8, 4
    jal  x0, A
B:`,
    quick: `    lw   x6, 0(x0)
A:  lw   x6, 0(x6)
    jalr x1, 0(x6)
    addi x8, x8, 4
    lw   x6, 0(x8)
    bne  x6, x0, A`,
    hints: ["There are two walks: from the animal to its table, then from the table to the function. That's two `lw` in a row, like the treasure map twice.", "Call with `jalr x1, 0(x6)`, so that x1 remembers the way back.", "The animals use x5 while they speak. Keep your own address in `x8`."],
    cpp: `for (Animal** a = row; *a; a++)
    (*a)->speak();   // virtual void speak()`,
    after: "This is what virtual does in C++. An object with virtual functions starts with a hidden pointer to its class's table, and a virtual call is two loads and a jalr. A normal call is one jal.",
    rv: "jalr is the only instruction that jumps to an address from a register. The target comes out of the ALU, so your PC multiplexer needs an input for it."
  },
  {
    id: "inside",
    name: "The crab inside",
    friend: "shiomaneki",
    cells: 16,
    news: ["lui", "auipc"],
    brief: "Be the CPU. The word at 0 is a real instruction. Do what it says.",
    goal: "Be the CPU. The word at 0 is a real instruction, an add or a sub. Its registers x0 to x7 are the spots from 32 to 60. Do what it says.",
    lesson: "An instruction is a number with fields inside. Bits 7 to 11 are rd, bits 15 to 19 are rs1, and bits 20 to 24 are rs2. Bit 30 is 1 for sub and 0 for add. Shift and mask to get them out.",
    hex: [0],
    beaches: (r) => {
      const make = (rd, a, b, sub, regs2) => {
        const w = sub << 30 | b << 20 | a << 15 | rd << 7 | 51 | 0, after = [...regs2];
        if (rd) after[rd] = sub ? regs2[a] - regs2[b] : regs2[a] + regs2[b];
        return { sand: [w, _, _, _, _, _, _, _, ...regs2], goal: Object.fromEntries(after.map((v, i) => [32 + i * 4, v])) };
      };
      const regs = () => [0, ...r.list(7, 1, 99)];
      return [
        make(3, 1, 2, 0, [0, 25, 17, 60, 4, 81, 9, 33]),
        make(5, 6, 7, 1, regs()),
        make(0, 4, 5, 0, regs()),
        make(7, 7, 7, 1, regs()),
        make(1, 0, 6, 1, regs()),
        ...Array.from({ length: 8 }, () => make(r.int(1, 7), r.int(0, 7), r.int(0, 7), r.int(0, 1), regs()))
      ];
    },
    size: 15,
    cycles: 14,
    small: `    lw   x5, 0(x0)      # fetch
    srli x6, x5, 13     # rs1 is at bit 15. Two fewer, so it's already times 4
    andi x6, x6, 124    # keep the 5 bits of rs1 x 4
    lw   x6, 32(x6)     # read register rs1
    srli x7, x5, 18     # the same for rs2
    andi x7, x7, 124
    lw   x7, 32(x7)
    slli x8, x5, 1      # bit 30 is now the sign bit
    bge  x8, x0, A
    sub  x7, x0, x7     # sub: add the negative
A:  add  x6, x6, x7     # execute
    srli x8, x5, 5      # rd x 4
    andi x8, x8, 124
    beq  x8, x0, B      # x0 never changes
    sw   x6, 32(x8)     # write back
B:`,
    hints: ["To get rs1: `srli x6, x5, 15`, then `andi x6, x6, 31`. Multiply by 4 to turn a register number into an address, and the registers start at 32.", "For add or sub, get bit 30 out the same way and branch on it.", "One beach writes to register 0. What does a real RISC-V CPU do then?", "To save steps, shift by two places fewer and mask with 124. The number then comes out already multiplied by 4."],
    cpp: `int rd = w >> 7 & 31;
int a = w >> 15 & 31, b = w >> 20 & 31;
bool sub = w >> 30 & 1;
if (rd) x[rd] = sub ? x[a] - x[b]
                    : x[a] + x[b];`,
    after: "Fetch, decode, read registers, execute, write back. You just wrote a small CPU in its own machine code.",
    rv: "This is CrabRV. The hardware does the same five steps, only all at once and on every tick of the clock. You're ready to build it."
  }
];
var BY_ID = Object.fromEntries(LEVELS.map((l, i) => [l.id, i]));

// src/core/friends.js
var FRIENDS = {
  neko: { kana: "ねこ", romaji: "neko", en: "cat", other: ["reko", "wako"], tip: "ね (ne) ends in a loop. れ (re) kicks outward, and わ (wa) curves in.", why: "A copycat, of course." },
  rakko: { kana: "らっこ", romaji: "rakko", en: "sea otter", other: ["chikko", "rako"], tip: "ら (ra) has a loose tick on top, ち (chi) has a bar across. The small っ doubles the k.", why: "Sea otters juggle stones while they float." },
  kurage: { kana: "くらげ", romaji: "kurage", en: "jellyfish", other: ["kuchige", "kurake"], tip: "ら is ra. The two ticks on げ turn ke into ge.", why: "It's about 95% water, so it's nearly nothing." },
  hitode: { kana: "ひとで", romaji: "hitode", en: "starfish", other: ["hetode", "hitote"], tip: "ひ is a wide grin: hi. The two ticks on で turn te into de.", why: `Sounds just like "a person's hand". Five fingers for doing sums.` },
  kame: { kana: "かめ", romaji: "kame", en: "turtle", other: ["kanu", "kane"], tip: "め (me) has no loop at the end. ぬ (nu) has one.", why: "Sea turtles always find their way back to the beach where they were born." },
  hebi: { kana: "へび", romaji: "hebi", en: "snake", other: ["hibi", "hehi"], tip: "へ is a small hill: he. The two ticks on び turn hi into bi.", why: "This one is chasing its own tail." },
  inu: { kana: "いぬ", romaji: "inu", en: "dog", other: ["ime", "ine"], tip: "ぬ (nu) ends in a loop. め (me) doesn't.", why: "Somebody had to walk him." },
  kujira: { kana: "くじら", romaji: "kujira", en: "whale", other: ["kujichi", "kushira"], tip: "ら (ra) has a loose tick on top. じ is し with two ticks: ji.", why: "The bigger one, whoever you compare it with." },
  iruka: { kana: "いるか", romaji: "iruka", en: "dolphin", other: ["iroka", "iraka"], tip: "る (ru) ends in a loop. ろ (ro) stays open.", why: "Nobody here jumps higher." },
  kabutomushi: { kana: "かぶとむし", romaji: "kabutomushi", en: "rhinoceros beetle", other: ["kabutosushi", "kafutomushi"], tip: "む is mu: a loop, with a loose dash at the top right.", why: "むし means bug. So this is the bug you found." },
  ebi: { kana: "えび", romaji: "ebi", en: "shrimp", other: ["ehi", "eki"], tip: "ひ is hi, and two ticks make it び: bi.", why: "Shrimp swim backwards when they're in a hurry." },
  ika: { kana: "いか", romaji: "ika", en: "squid", other: ["iga", "ike"], tip: "か is ka. With two ticks, が, it would be ga.", why: "Eight arms and two tentacles. That makes ten." },
  hirame: { kana: "ひらめ", romaji: "hirame", en: "flounder", other: ["hichime", "hiranu"], tip: "ひ hi, ら ra, め me. No loop at the end of め.", why: "Both of its eyes are on the same side. Odd." },
  nezumi: { kana: "ねずみ", romaji: "nezumi", en: "mouse", other: ["rezumi", "wazumi"], tip: "ね (ne) ends in a loop. れ (re) and わ (wa) don't.", why: "ねずみ算, mouse arithmetic, is Japanese for growing by multiplying." },
  kamome: { kana: "かもめ", romaji: "kamome", en: "seagull", other: ["kamonu", "kashime"], tip: "も (mo) is し (shi) with two bars across. め has no loop, so it isn't ぬ.", why: "Somebody has to deliver the post." },
  ahiru: { kana: "あひる", romaji: "ahiru", en: "duck", other: ["ohiru", "ahiro"], tip: "おひる, with お, is lunch. あひる is the duck.", why: "Never learned to whisper." },
  hotaru: { kana: "ほたる", romaji: "hotaru", en: "firefly", other: ["hataru", "hotaro"], tip: "ほ (ho) has two bars across, は (ha) has one. る (ru) closes its loop.", why: "Brings its own lantern." },
  tanuki: { kana: "たぬき", romaji: "tanuki", en: "raccoon dog", other: ["tameki", "nanuki"], tip: "ぬ (nu) ends in a loop, め (me) doesn't.", why: "In stories, tanuki can disguise themselves as anything." },
  tako: { kana: "たこ", romaji: "tako", en: "octopus", other: ["nako", "tago"], tip: "た (ta) ends in two short strokes. な (na) ends in a loop.", why: "With eight arms it counts in octal. You taught it decimal." },
  manbou: { kana: "まんぼう", romaji: "manbou", en: "ocean sunfish", other: ["honbou", "manpou"], tip: "ま (ma) has two bars. ほ (ho) has them too, plus a stroke on the left.", why: "Likes to lie flat on calm water and sunbathe." },
  tsuru: { kana: "つる", romaji: "tsuru", en: "crane", other: ["shiru", "tsuro"], tip: "つ (tsu) lies flat. し (shi) stands up.", why: "Cranes travel in a tidy line." },
  hato: { kana: "はと", romaji: "hato", en: "pigeon", other: ["hoto", "mato"], tip: "は (ha) has one bar across. ほ (ho) has two. ま (ma) has no stroke on the left.", why: "Goes where you send it, and always comes back." },
  fukurou: { kana: "ふくろう", romaji: "fukurou", en: "owl", other: ["fukuruu", "fukunou"], tip: "ろ (ro) stays open. る (ru) ends in a loop.", why: '"Who?" is all it ever asks.' },
  shiomaneki: { kana: "しおまねき", romaji: "shiomaneki", en: "fiddler crab", other: ["shiomareki", "tsuomaneki"], tip: "し (shi) stands up, ま (ma) has two bars, and ね (ne) ends in a loop.", why: `That's him. The name means "the one who calls in the tide".` }
};

// src/core/asm.js
var REG = {};
for (let i = 0; i < 32; i++) {
  REG["x" + i] = i;
  REG[ABI[i]] = i;
}
REG.fp = 8;
var Oops = class extends Error {
};
var oops = (t) => {
  throw new Oops(t);
};
function parseReg(t) {
  const r = REG[(t || "").trim().toLowerCase()];
  return r === void 0 ? null : r;
}
var ESC = { n: 10, t: 9, r: 13, 0: 0, "\\": 92, "'": 39, '"': 34 };
function charCode(t) {
  const m = /^'(\\?)(.)'$/su.exec(t);
  if (!m) return null;
  return m[1] ? ESC[m[2]] ?? m[2].codePointAt(0) : m[2].codePointAt(0);
}
function parseNumber(t) {
  t = t.trim().replace(/_/g, "");
  const c = charCode(t);
  if (c !== null) return c;
  const m = /^([+-]?)(0x[0-9a-f]+|0b[01]+|\d+)$/i.exec(t);
  if (!m) return null;
  const v = Number(m[2]);
  return m[1] === "-" ? -v : v;
}
function evaluate(t, labels) {
  t = t.trim();
  const hl = /^%(hi|lo)\((.+)\)$/i.exec(t);
  if (hl) {
    const v = evaluate(hl[2], labels);
    return hl[1].toLowerCase() === "hi" ? v + 2048 >>> 12 & 1048575 : v << 20 >> 20;
  }
  const whole = parseNumber(t);
  if (whole !== null) return whole;
  const parts = t.match(/[+-]?\s*(?:'\\?.'|[\w.$]+)/gu);
  if (!parts || parts.join("").replace(/\s/g, "") !== t.replace(/\s/g, "")) oops(`I can't read "${t}" as a number.`);
  let sum = 0;
  for (const p of parts) {
    const neg = p[0] === "-", name = p.replace(/^[+-]\s*/, "");
    let v = parseNumber(name);
    if (v === null) v = labels.get(name);
    if (v === void 0) oops(`There's no label called "${name}".`);
    sum += neg ? -v : v;
  }
  return sum;
}
function stripComment(line) {
  let q = null;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (q) {
      if (c === "\\") i++;
      else if (c === q) q = null;
      continue;
    }
    if (c === '"' || c === "'") {
      q = c;
      continue;
    }
    if (c === "#" || c === ";" || c === "/" && line[i + 1] === "/") return line.slice(0, i);
  }
  return line;
}
function splitArgs(t) {
  const out = [];
  let cur = "", q = null, depth = 0;
  for (let i = 0; i < t.length; i++) {
    const c = t[i];
    if (q) {
      cur += c;
      if (c === "\\") cur += t[++i] ?? "";
      else if (c === q) q = null;
      continue;
    }
    if (c === '"' || c === "'" && /^'(\\.|[^\\])'/su.test(t.slice(i))) {
      q = c;
      cur += c;
      continue;
    }
    if (c === "(") depth++;
    if (c === ")") depth--;
    if (c === "," && depth <= 0) {
      out.push(cur.trim());
      cur = "";
    } else cur += c;
  }
  if (cur.trim() || out.length) out.push(cur.trim());
  return out;
}
function stringBytes(t) {
  if (!/^"(?:[^"\\]|\\.)*"$/su.test(t)) oops("Text needs double quotes around it.");
  const s = t.slice(1, -1).replace(/\\x([0-9a-f]{2})|\\(.)/gsu, (_2, h, c) => h ? String.fromCharCode(parseInt(h, 16)) : c in ESC ? String.fromCharCode(ESC[c]) : c);
  return [...new TextEncoder().encode(s)];
}
var reg = (t) => {
  const r = parseReg(t);
  if (r === null) oops(t ? `"${t}" isn't a register. They go from x0 to x31.` : "A register is missing.");
  return r;
};
var need = (a, n, how) => {
  if (a.length !== n || a.some((x) => x === "")) oops(`Write it like this: ${how}`);
};
var HOW = {
  rd: "x5",
  rs1: "x6",
  rs2: "x7",
  imm: "12",
  to: "label"
};
function example(op) {
  const o = operands(op);
  if (ISA[op].load || ISA[op].store || op === "jalr") return `${op} x5, 0(x6)`;
  return `${op} ${o.map((k) => HOW[k]).join(", ")}`;
}
var SHORT = {
  nop: (a) => (need(a, 0, "nop"), [["addi", { rd: 0, rs1: 0, imm: "0" }]]),
  mv: (a) => (need(a, 2, "mv x5, x6"), [["addi", { rd: reg(a[0]), rs1: reg(a[1]), imm: "0" }]]),
  not: (a) => (need(a, 2, "not x5, x6"), [["xori", { rd: reg(a[0]), rs1: reg(a[1]), imm: "-1" }]]),
  neg: (a) => (need(a, 2, "neg x5, x6"), [["sub", { rd: reg(a[0]), rs1: 0, rs2: reg(a[1]) }]]),
  seqz: (a) => (need(a, 2, "seqz x5, x6"), [["sltiu", { rd: reg(a[0]), rs1: reg(a[1]), imm: "1" }]]),
  snez: (a) => (need(a, 2, "snez x5, x6"), [["sltu", { rd: reg(a[0]), rs1: 0, rs2: reg(a[1]) }]]),
  sltz: (a) => (need(a, 2, "sltz x5, x6"), [["slt", { rd: reg(a[0]), rs1: reg(a[1]), rs2: 0 }]]),
  sgtz: (a) => (need(a, 2, "sgtz x5, x6"), [["slt", { rd: reg(a[0]), rs1: 0, rs2: reg(a[1]) }]]),
  j: (a) => (need(a, 1, "j label"), [["jal", { rd: 0, to: a[0] }]]),
  jr: (a) => (need(a, 1, "jr x1"), [["jalr", { rd: 0, rs1: reg(a[0]), imm: "0" }]]),
  ret: (a) => (need(a, 0, "ret"), [["jalr", { rd: 0, rs1: 1, imm: "0" }]]),
  call: (a) => (need(a, 1, "call label"), [["jal", { rd: 1, to: a[0] }]]),
  tail: (a) => (need(a, 1, "tail label"), [["jal", { rd: 0, to: a[0] }]])
};
for (const [name, op, flip] of [["beqz", "beq"], ["bnez", "bne"], ["bltz", "blt"], ["bgez", "bge"], ["bgtz", "blt", 1], ["blez", "bge", 1]])
  SHORT[name] = (a) => (need(a, 2, `${name} x5, label`), [[op, flip ? { rs1: 0, rs2: reg(a[0]), to: a[1] } : { rs1: reg(a[0]), rs2: 0, to: a[1] }]]);
for (const [name, op] of [["bgt", "blt"], ["ble", "bge"], ["bgtu", "bltu"], ["bleu", "bgeu"]])
  SHORT[name] = (a) => (need(a, 3, `${name} x5, x6, label`), [[op, { rs1: reg(a[1]), rs2: reg(a[0]), to: a[2] }]]);
var SHORTHAND = [...Object.keys(SHORT), "li", "la"];
var OTHERS = {
  mul: "RV32I has no multiply. You can build one from shifts and adds.",
  div: "RV32I has no divide. Subtract in a loop instead.",
  rem: "RV32I has no remainder. Subtract in a loop instead.",
  ecall: "There's no operating system on this beach, so ecall has nobody to call.",
  ebreak: "ebreak isn't needed here: the program stops when it runs out of steps.",
  fence: "fence isn't needed here: there's only one crab.",
  mulh: "RV32I has no multiply.",
  subi: "There is no subi. Use addi with a minus sign."
};
function memArg(t) {
  const m = /^(.*)\(\s*([\w]+)\s*\)$/s.exec(t);
  if (m && !/^%(hi|lo)$/i.test(m[1].trim())) return { imm: m[1].trim() || "0", rs1: reg(m[2]) };
  return { imm: t, rs1: 0 };
}
function real(op, a) {
  const d = ISA[op], how = example(op);
  if (d.load) {
    need(a, 2, how);
    return { rd: reg(a[0]), ...memArg(a[1]) };
  }
  if (d.store) {
    need(a, 2, how);
    return { rs2: reg(a[0]), ...memArg(a[1]) };
  }
  if (op === "jalr") {
    if (a.length === 1) return { rd: 1, .../\(/.test(a[0]) ? memArg(a[0]) : { rs1: reg(a[0]), imm: "0" } };
    if (a.length === 3) return { rd: reg(a[0]), rs1: reg(a[1]), imm: a[2] };
    need(a, 2, how);
    return { rd: reg(a[0]), .../\(/.test(a[1]) ? memArg(a[1]) : { rs1: reg(a[1]), imm: "0" } };
  }
  if (op === "jal") {
    if (a.length === 1) return { rd: 1, to: a[0] };
    need(a, 2, how);
    return { rd: reg(a[0]), to: a[1] };
  }
  if (d.branch) {
    need(a, 3, how);
    return { rs1: reg(a[0]), rs2: reg(a[1]), to: a[2] };
  }
  if (d.fmt === "U") {
    need(a, 2, how);
    return { rd: reg(a[0]), imm: a[1] };
  }
  need(a, 3, how);
  if (d.fmt === "R") return { rd: reg(a[0]), rs1: reg(a[1]), rs2: reg(a[2]) };
  if (parseReg(a[2]) !== null) oops(`${op} needs a number at the end. To use a register there, write ${op.replace(/i(u?)$/, "$1")}.`);
  return { rd: reg(a[0]), rs1: reg(a[1]), imm: a[2] };
}
function assemble(text, { origin = 0 } = {}) {
  const errors = [], items = [], data = [], equ = /* @__PURE__ */ new Map(), codeLabels = /* @__PURE__ */ new Map(), dataLabels = /* @__PURE__ */ new Map();
  let where = "text", at = origin;
  const lines = text.split(/\r?\n/);
  lines.forEach((full, n) => {
    const line = n + 1;
    try {
      let t = stripComment(full).trim();
      for (let m2; m2 = /^([A-Za-z_.$][\w.$]*|\d+)\s*:\s*/.exec(t); ) {
        const name = m2[1];
        if (codeLabels.has(name) || dataLabels.has(name) || equ.has(name)) oops(`The label "${name}" is used twice.`);
        if (name in REG) oops(`"${name}" is a register, so it can't be a label.`);
        if (where === "text") codeLabels.set(name, items.length);
        else dataLabels.set(name, at);
        t = t.slice(m2[0].length);
      }
      if (!t) return;
      const m = /^(\S+)\s*(.*)$/s.exec(t);
      const op = m[1].toLowerCase(), args = splitArgs(m[2]);
      if (op[0] === ".") {
        const num = (x) => evaluate(x, new Map([...equ, ...dataLabels]));
        if (op === ".text") where = "text";
        else if (op === ".data" || op === ".rodata" || op === ".bss") where = "data";
        else if (op === ".section") where = /text/.test(args[0]) ? "text" : "data";
        else if (op === ".equ" || op === ".set") {
          need(args, 2, ".equ NAME, 12");
          equ.set(args[0], num(args[1]));
        } else if (op === ".org") {
          need(args, 1, ".org 0x400");
          at = num(args[0]);
        } else if ([".word", ".half", ".short", ".byte"].includes(op)) {
          if (!args.length) oops(`${op} needs at least one number.`);
          const size = op === ".word" ? 4 : op === ".byte" ? 1 : 2;
          for (const a of args) {
            data.push({ at, size, expr: a, line });
            at += size;
          }
          if (where === "text") where = "data", oops("Put .data on a line of its own before your data.");
        } else if ([".asciz", ".string", ".ascii"].includes(op)) {
          for (const a of args) {
            const b = stringBytes(a);
            if (op !== ".ascii") b.push(0);
            data.push({ at, bytes: b, line });
            at += b.length;
          }
        } else if ([".zero", ".space", ".skip"].includes(op)) at += num(args[0] || "0");
        else if (op === ".align" || op === ".p2align") {
          const k = 1 << num(args[0] || "2");
          at = Math.ceil(at / k) * k;
        } else if (op === ".balign") {
          const k = num(args[0] || "4");
          at = Math.ceil(at / k) * k;
        } else if (![".globl", ".global", ".option", ".type", ".size", ".file", ".ident", ".attribute", ".local", ".comm", ".cfi_startproc", ".cfi_endproc"].includes(op)) oops(`I don't know ${op}.`);
        return;
      }
      if (where !== "text") oops("This line is in the .data part. Put .text before your instructions.");
      if (op in ISA) items.push({ op, line, ...real(op, args) });
      else if (op in SHORT) for (const [o, f] of SHORT[op](args)) items.push({ op: o, line, short: op, ...f });
      else if (op === "li" || op === "la") {
        need(args, 2, op === "li" ? "li x5, 1000" : "la x5, label");
        const v = op === "li" ? parseNumber(args[1]) : null;
        if (op === "li" && v === null && !equ.has(args[1]) && !/[+-]/.test(args[1])) oops(`"${args[1]}" isn't a number.`);
        items.push({ op: "li", line, short: op, rd: reg(args[0]), value: args[1], wide: false });
        items.push({ op: "li2", line, short: op, rd: reg(args[0]), value: args[1], skip: true });
      } else oops(OTHERS[op] || `There's no instruction called "${m[1]}".`);
    } catch (e) {
      if (!(e instanceof Oops)) throw e;
      errors.push({ line, text: e.message });
    }
  });
  let labels, pos;
  const place = () => {
    pos = [];
    let n = 0;
    for (const it of items) {
      pos.push(n);
      if (!it.skip) n++;
    }
    pos.push(n);
    labels = new Map([...equ, ...dataLabels]);
    for (const [k, i] of codeLabels) labels.set(k, pos[i] * 4);
  };
  for (let round = 0; round < 8; round++) {
    place();
    let moved = false;
    items.forEach((it, k) => {
      if (it.op !== "li" || it.wide) return;
      let v;
      try {
        v = evaluate(it.value, labels);
      } catch {
        return;
      }
      if (v < -2048 || v > 2047) {
        it.wide = true;
        items[k + 1].skip = false;
        moved = true;
      }
    });
    if (!moved) break;
  }
  place();
  const ins = [], lineOf = [];
  const total = pos[items.length];
  for (const it of items) {
    if (it.skip) continue;
    const pc = ins.length * 4;
    lineOf.push(it.line);
    try {
      if (it.op === "li" || it.op === "li2") {
        const v = evaluate(it.value, labels);
        if (v < -2147483648 || v > 4294967295) oops(`${it.value} doesn't fit in 32 bits.`);
        const lo = v << 20 >> 20, hi = v - lo >>> 12 & 1048575;
        if (it.op === "li") ins.push(it.wide ? { op: "lui", rd: it.rd, imm: hi } : { op: "addi", rd: it.rd, rs1: 0, imm: v });
        else ins.push({ op: "addi", rd: it.rd, rs1: it.rd, imm: lo });
        continue;
      }
      const d = ISA[it.op], o = { op: it.op };
      for (const k of ["rd", "rs1", "rs2"]) if (it[k] !== void 0) o[k] = it[k];
      if (it.to !== void 0) {
        let target = labels.get(it.to);
        const numeric = parseNumber(it.to);
        const local = /^(\d+)([bf])$/.exec(it.to);
        if (local) oops(`Use a named label instead of "${it.to}".`);
        if (target === void 0 && numeric !== null) target = pc + numeric;
        if (target === void 0) oops(`There's no label called "${it.to}".`);
        if (dataLabels.has(it.to)) oops(`"${it.to}" is data, so you can't jump to it.`);
        o.imm = target - pc;
        o.to = target / 4;
        if (target % 4 || target < 0 || target > total * 4) oops("That jump lands outside the program.");
        const [lo, hi] = immRange(it.op);
        if (o.imm < lo || o.imm > hi) oops("That label is too far away for this instruction.");
      } else if (it.imm !== void 0) {
        const v = evaluate(it.imm, labels), [lo, hi] = immRange(it.op);
        if (v < lo || v > hi) {
          oops(d.shift ? `You can shift by 0 to 31, not ${v}.` : d.fmt === "U" ? `${it.op} takes 0 to 0xFFFFF.` : `${v} doesn't fit here. ${it.op} can hold -2048 to 2047.${it.op === "addi" ? " For bigger numbers write li." : ""}`);
        }
        o.imm = v;
      }
      ins.push(o);
    } catch (e) {
      if (!(e instanceof Oops)) throw e;
      errors.push({ line: it.line, text: e.message });
      ins.push({ op: "addi", rd: 0, rs1: 0, imm: 0 });
    }
  }
  let dataSize = 0;
  const chunks = [];
  for (const d of data) {
    try {
      if (d.bytes) {
        chunks.push({ at: d.at, bytes: d.bytes });
        dataSize = Math.max(dataSize, d.at + d.bytes.length);
        continue;
      }
      const v = evaluate(d.expr, labels), bits = d.size * 8;
      if (v < -(2 ** (bits - 1)) || v >= 2 ** bits) oops(`${d.expr} doesn't fit in ${d.size} byte${d.size > 1 ? "s" : ""}.`);
      const b = [];
      let u = v < 0 ? v + 2 ** bits : v;
      for (let i = 0; i < d.size; i++) {
        b.push(u & 255);
        u = Math.floor(u / 256);
      }
      chunks.push({ at: d.at, bytes: b });
      dataSize = Math.max(dataSize, d.at + d.size);
    } catch (e) {
      if (!(e instanceof Oops)) throw e;
      errors.push({ line: d.line, text: e.message });
    }
  }
  errors.sort((a, b) => a.line - b.line);
  return { ins, words: ins.map(encode), data: chunks, dataSize, labels, codeLabels: new Map([...codeLabels].map(([k, i]) => [k, pos[i]])), lineOf, errors };
}

// src/core/judge.js
function lockedOf(level) {
  if (!level._locked) {
    const a = level.locked ? assemble(level.locked) : { ins: [], codeLabels: /* @__PURE__ */ new Map() };
    level._locked = { ins: a.ins, labels: a.codeLabels };
  }
  return level._locked;
}
function parseFor(level, text) {
  const lock = level.locked || "", n = lockedOf(level).ins.length, skip = lock ? lock.split("\n").length : 0;
  const a = assemble(lock ? lock + "\n" + text : text);
  return { ins: a.ins.slice(n), errors: a.errors.map((e) => ({ ...e, line: e.line - skip })), lineOf: a.lineOf.slice(n).map((l) => l - skip) };
}

// test/e2e/robot-core.mjs
var exact = (t) => new RegExp(`^${t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}$`);
var reg2 = (p, r) => p.locator(".reg b", { hasText: exact("x" + r) }).tap();
async function number(p, v) {
  for (const c of String(Math.abs(v))) await p.locator(".key", { hasText: exact(c) }).tap();
  if (v < 0) await p.locator('.key[aria-label="Change the sign"]').tap();
}
async function add(p, i, base, count) {
  if (!await p.locator(".opkey").count()) await p.locator(".add").tap();
  await p.locator(".opkey b", { hasText: exact(i.op) }).tap();
  let ok = true;
  const order = ISA[i.op].load || ISA[i.op].store || i.op === "jalr" ? [operands(i.op)[0], "imm", "rs1"] : operands(i.op);
  for (const k of order) {
    if (k === "to") {
      if (i.to < base) {
        await p.locator(`.row.part[data-n="${i.to}"] .strip`).tap();
      } else if (i.to - base < count) await p.locator(`.row[data-n="${i.to}"] .strip`).tap({ position: { x: 200, y: 20 } });
      else {
        ok = false;
        await p.locator(".deck .btn").tap();
      }
    } else if (k === "imm") {
      await number(p, i.imm);
      await p.locator(".tools .btn").tap();
    } else await reg2(p, i[k]);
  }
  return ok;
}
async function enter(p, level, text) {
  const ins = parseFor(level, text).ins, base = lockedOf(level).ins.length, later = [];
  for (const [n, i] of ins.entries()) if (!await add(p, i, base, n)) later.push(n);
  await p.locator(".tools .btn").tap();
  for (const n of later) {
    await p.locator(`.row[data-n="${base + n}"] .arg.to`).tap();
    const to = ins[n].to;
    if (to - base >= ins.length) await p.locator(".strip.end").tap();
    else await p.locator(`.row[data-n="${to}"] .strip`).tap({ position: { x: 200, y: 20 } });
  }
}
export {
  FRIENDS,
  LEVELS,
  enter,
  exact,
  parseFor as parse
};
