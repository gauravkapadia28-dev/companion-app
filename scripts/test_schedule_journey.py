"""Callable journey checks for a fictional disposable emulator screen."""
from b05_verify import find, require


def tap_node(j, node):
    require(node is not None, "node is missing")
    j.tap_node(node)


def schedule(j, wake, sleep):
    root = j.screen()
    wake_label = f"Wakes at: {wake}"
    sleep_label = f"Sleeps at: {sleep}"
    require(find(root, wake_label, exact=True) is not None,
            f"missing visible wake label: {wake_label}")
    require(find(root, sleep_label, exact=True) is not None,
            f"missing visible sleep label: {sleep_label}")

    wake_node = find(root, wake_label, exact=True)
    tap_node(j, wake_node)
    j.tap("Cancel")
    j.wait(wake_label)

    root = j.screen()
    require(find(root, wake_label, exact=True) is not None,
            f"wake label changed after back: {wake_label}")
    require(find(root, sleep_label, exact=True) is not None,
            f"sleep label changed after back: {sleep_label}")
