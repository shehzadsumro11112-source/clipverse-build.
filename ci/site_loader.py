"""Loads ci/site.py under its own name ("site" is also a module of Python itself)."""
import importlib.util
import os
import sys

_spec = importlib.util.spec_from_file_location("rb_test_site", os.path.join(os.path.dirname(__file__), "site.py"))
site = importlib.util.module_from_spec(_spec)
sys.modules["rb_test_site"] = site
_spec.loader.exec_module(site)
