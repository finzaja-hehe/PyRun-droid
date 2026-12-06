import sys
import time
import ctypes
import builtins
import threading
import traceback

_globals = {"__name__": "__main__"}
_tid = None


class _Out:
    """Pengganti sys.stdout: kirim teks langsung ke layar."""

    def __init__(self, bridge):
        self.bridge = bridge

    def write(self, s):
        if s:
            self.bridge.write(s)
        return len(s)

    def flush(self):
        pass

    def isatty(self):
        return False


def _ask(bridge, prompt):
    prompt = str(prompt)
    bridge.write(prompt)
    return str(bridge.ask(prompt))


def run(code, bridge):
    global _tid
    _tid = threading.get_ident()
    old = (sys.stdout, sys.stderr, builtins.input)
    sys.stdout = sys.stderr = _Out(bridge)
    builtins.input = lambda prompt="": _ask(bridge, prompt)
    t0 = time.time()
    try:
        exec(compile(code, "<kode>", "exec"), _globals)
    except KeyboardInterrupt:
        print("\n[dihentikan]")
    except BaseException:
        traceback.print_exc()
    finally:
        sys.stdout, sys.stderr, builtins.input = old
        _tid = None
    return "[selesai %.2f detik]" % (time.time() - t0)


def stop():
    if _tid is not None:
        ctypes.pythonapi.PyThreadState_SetAsyncExc(
            ctypes.c_ulong(_tid), ctypes.py_object(KeyboardInterrupt)
        )


def reset():
    _globals.clear()
    _globals["__name__"] = "__main__"
