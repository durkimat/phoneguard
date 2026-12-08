"""Load the Home Assistant test harness when it is installed.

test_api.py runs without Home Assistant; test_integration.py needs
pytest-homeassistant-custom-component (see README).
"""

import importlib.util

if importlib.util.find_spec("pytest_homeassistant_custom_component") is not None:
    pytest_plugins = ["pytest_homeassistant_custom_component"]
