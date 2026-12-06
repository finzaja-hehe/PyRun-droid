import io
import sys
import contextlib
import traceback

_globals = {"__name__": "__main__"}


def run(code):
    """Jalankan kode Python, kembalikan output + error sebagai teks."""
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf), contextlib.redirect_stderr(buf):
        try:
            exec(compile(code, "<kode>", "exec"), _globals)
        except BaseException:
            traceback.print_exc()
    return buf.getvalue()


def reset():
    _globals.clear()
    _globals["__name__"] = "__main__"
