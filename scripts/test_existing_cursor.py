from b05_verify import fields, require


def existing_cursor(j):
    j.tap_node(fields(j.screen())[1])
    j.shell("input keyevent KEYCODE_MOVE_END")
    j.shell("input text K")
    j.wait("amberK")
    j.restart()
    j.wait("Edit detail")
    require(fields(j.screen())[1].get("focused") == "true", "Lost tag focus")
    j.shell("input text P")
    j.wait("amberKP")
    j.tap("Cancel")
