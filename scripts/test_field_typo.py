"""Start in Who they are with no custom fields. Leave the change private."""
from b05_verify import fields, find, require


def field_typo(j):
    def open_list(label):
        j.tap("Manage fields")
        j.wait("Create field")
        root = j.screen()
        require(sum(n.get("text") == label for n in root.iter("node")) == 1,
                f"Expected one {label} field")
        other = "Meado" if label == "Meadow" else "Meadow"
        require(find(root, other) is None, f"Unexpected {other} field")

    j.tap("Manage fields")
    j.tap("Create field")
    j.wait("Field name")
    j.type(0, "Meado")
    j.hide_keyboard()
    j.tap("Done")
    open_list("Meado")
    j.tap("Meado")
    for action in ("Cancel", "Done"):
        j.tap("Rename field")
        j.wait("Correct a typo")
        boxes = fields(j.screen())
        require(len(boxes) == 1 and boxes[0].get("text") == "Meado", "Expected original Meado")
        j.tap_node(boxes[0])
        j.shell("input keyevent KEYCODE_MOVE_END")
        j.shell("input text w")
        j.hide_keyboard()
        j.wait("Meadow")
        j.tap("Correct a typo")
        j.wait("The misspelling won't become a search term.")
        j.tap(action)
        if action == "Cancel":
            j.wait("Rename field")
            j.wait("Meado")
    open_list("Meadow")
    j.tap("Close")
    j.wait("Who they are")
