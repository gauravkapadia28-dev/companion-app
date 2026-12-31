"""Verify both sets of habits on the saved How they text screen."""
from b05_verify import find, require


def pace(j, reply, first, edit=False):
    root = j.screen()
    groups = (("Quick", "Steady", "Slow", "Patchy"), ("Rarely", "Sometimes", "Often"))
    for labels, requested in zip(groups, (reply, first)):
        require(requested in labels, f"Unknown chip {requested}")
        node = find(root, requested)
        require(node is not None, f"Missing {requested}")
        if edit:
            j.tap_node(node)
    if edit:
        root = j.screen()
    parents = {child: parent for parent in root.iter() for child in parent}
    selected = set()
    for label in groups[0] + groups[1]:
        node = find(root, label)
        require(node is not None, f"Missing {label}")
        while node is not None:
            if node.get("selected") == "true" or node.get("checked") == "true":
                selected.add(label)
                break
            node = parents.get(node)
    require(selected == {reply, first}, f"Unexpected pace selection {selected}")
