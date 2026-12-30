# The reference for tools/dlltest.py: the same calls to the real nsew_native.dll. Needs 32-bit PowerShell:
#   C:\Windows\SysWOW64\WindowsPowerShell\v1.0\powershell.exe -ExecutionPolicy Bypass -File tools\dlltest.ps1 <dir of the DLL> <out.txt>
param([string]$DllDir, [string]$Out)
$env:PATH = "$DllDir;$env:PATH"
Add-Type -TypeDefinition @'
using System; using System.IO; using System.Runtime.InteropServices; using System.Text;
public static class Nsew {
  const string D = "nsew_native.dll"; const CallingConvention C = CallingConvention.Cdecl;
  [StructLayout(LayoutKind.Sequential)] public struct R { public int l, t, r, b; }
  [DllImport(D, CallingConvention = C)] static extern IntPtr rectangle_optimiser_new();
  [DllImport(D, CallingConvention = C)] static extern void rectangle_optimiser_delete(IntPtr o);
  [DllImport(D, CallingConvention = C)] static extern void rectangle_optimiser_reset(IntPtr o);
  [DllImport(D, CallingConvention = C)] static extern void rectangle_optimiser_submit(IntPtr o, ref R r);
  [DllImport(D, CallingConvention = C)] static extern void rectangle_optimiser_scan(IntPtr o);
  [DllImport(D, CallingConvention = C)] static extern int rectangle_optimiser_size(IntPtr o);
  [DllImport(D, CallingConvention = C)] static extern IntPtr rectangle_optimiser_get(IntPtr o, int i);
  static uint seed = 1;
  static int Rnd(uint n) { unchecked { seed = seed * 1103515245u + 12345u; } return (int)(((seed >> 16) & 0x7fff) % n); }
  public static void Run(string path) {
    var s = new StringBuilder(); var o = rectangle_optimiser_new();
    for (int t = 0; t < 2000; t++) {
      rectangle_optimiser_reset(o);
      for (int n = 1 + Rnd(12); n > 0; n--) {
        int l = Rnd(60), top = Rnd(60), w = 1 + Rnd(20), h = 1 + Rnd(20);
        var r = new R { l = l, t = top, r = l + w, b = top + h };
        rectangle_optimiser_submit(o, ref r);
      }
      rectangle_optimiser_scan(o);
      int c = rectangle_optimiser_size(o); s.Append(t).Append(':');
      for (int i = 0; i < c; i++) {
        var r = (R)Marshal.PtrToStructure(rectangle_optimiser_get(o, i), typeof(R));
        s.Append(' ').Append(r.l).Append(',').Append(r.t).Append(',').Append(r.r).Append(',').Append(r.b);
      }
      s.Append('\n');
    }
    rectangle_optimiser_delete(o); File.WriteAllText(path, s.ToString());
  }
}
'@
[Nsew]::Run($Out)
