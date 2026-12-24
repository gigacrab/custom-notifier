// Puts PicoRV32, an independent open-source core, behind the ports the testbench expects.
module crabrv (input clk, rst, output [31:0] imem_addr, input [31:0] imem_rdata,
  output [31:0] dmem_addr, output [31:0] dmem_wdata, output [3:0] dmem_we, input [31:0] dmem_rdata);
  wire valid, instr, trap; wire [31:0] addr, wdata; wire [3:0] strb; reg ready = 0;
  always @(posedge clk) ready <= !rst && valid && !ready;
  assign imem_addr = addr, dmem_addr = addr, dmem_wdata = wdata, dmem_we = valid && ready && !instr ? strb : 0;
  picorv32 #(.ENABLE_COUNTERS(0), .CATCH_MISALIGN(1), .CATCH_ILLINSN(1), .REGS_INIT_ZERO(0)) core (
    .clk(clk), .resetn(!rst), .trap(trap), .mem_valid(valid), .mem_instr(instr), .mem_ready(ready), .mem_addr(addr),
    .mem_wdata(wdata), .mem_wstrb(strb), .mem_rdata(instr ? imem_rdata : dmem_rdata), .pcpi_wr(1'b0), .pcpi_rd(0), .pcpi_wait(1'b0), .pcpi_ready(1'b0), .irq(0));
  always @(posedge clk) if (trap && !rst) $display("trap at %h", addr);
endmodule
