import builtins
import ctypes
import io
import os
import sys
import threading
import time
import traceback

_tid = None


class _Out(io.TextIOBase):
    """Pengganti sys.stdout / sys.stderr: kirim teks langsung ke layar."""

    def __init__(self, bridge, err=False):
        self._b = bridge
        self._err = err

    def write(self, s):
        s = str(s)
        if s:
            self._b.write(s, self._err)
        return len(s)

    def flush(self):
        pass

    def isatty(self):
        return False

    def writable(self):
        return True


def run(bridge, code, workdir, name):
    global _tid
    _tid = threading.get_ident()
    old = (sys.stdout, sys.stderr, builtins.input)
    out, err = _Out(bridge), _Out(bridge, True)
    sys.stdout, sys.stderr = out, err

    def _ask(prompt=""):
        prompt = str(prompt)
        if prompt:
            out.write(prompt)
        r = bridge.ask(prompt)
        if r is None:
            raise KeyboardInterrupt
        out.write(str(r) + "\n")
        return str(r)

    builtins.input = _ask
    os.makedirs(workdir, exist_ok=True)
    os.chdir(workdir)
    if workdir not in sys.path:
        sys.path.insert(0, workdir)
    for k, m in list(sys.modules.items()):
        f = getattr(m, "__file__", None)
        if f and f.startswith(workdir):
            del sys.modules[k]
    sys.argv = [name]
    g = {"__name__": "__main__", "__file__": os.path.join(workdir, name)}
    t0 = time.time()
    try:
        exec(compile(code, name, "exec"), g)
    except KeyboardInterrupt:
        err.write("\n[dihentikan]\n")
    except SystemExit:
        pass
    except BaseException:
        et, ev, tb = sys.exc_info()
        traceback.print_exception(et, ev, tb.tb_next or tb)
    finally:
        sys.stdout, sys.stderr, builtins.input = old
        _tid = None
    bridge.write("\n[selesai %.2f detik]\n" % (time.time() - t0), False)


def stop():
    t = _tid
    if t is not None:
        ctypes.pythonapi.PyThreadState_SetAsyncExc(
            ctypes.c_ulong(t), ctypes.py_object(KeyboardInterrupt)
        )


def packages():
    head = "Python " + sys.version.split()[0] + "\n\n"
    try:
        import importlib.metadata as md

        rows = sorted(
            "%s %s" % (d.metadata["Name"], d.version) for d in md.distributions()
        )
        return head + "\n".join(rows)
    except Exception as e:
        return head + "Gagal membaca paket: %s" % e
