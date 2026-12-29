"""Offline RunThree regression, starting at Mina's Who they are topic list."""
from b05_verify import centre, fields, find, require


def detail_suggest(j):
    j.wait("Who they are")
    j.tap("Add a detail")
    j.wait("The detail")
    j.type(0, "Finch")
    j.hide_keyboard()
    filing = "This detail will go in Unfiled."

    def unchanged():
        root = j.screen()
        boxes = fields(root)
        require(len(boxes) >= 2 and boxes[0].get("text") == "Finch", "Expected Finch in The detail")
        require(find(root, filing) is not None, "Expected Unfiled filing")
        require(find(root, "Ask AI") is None, "Unexpected open suggestions")
        return root, boxes

    root, boxes = unchanged()
    top, bottom = (centre(box)[1] for box in boxes[:2])
    button = next((n for n in root.iter("node") if n.get("text") == "Suggest"
                   and top < centre(n)[1] < bottom), None)
    require(button is not None, "No Suggest control for The detail")
    j.tap_node(button)
    require(j.wait("Ask AI").get("enabled") == "true", "Ask AI unavailable")
    j.tap("Close")
    unchanged()
    j.tap("Cancel")
    j.wait("Who they are")
