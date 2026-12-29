"""Start at the top of a fictional Relationship screen with blank answers."""
from b05_verify import centre, fields, find, require


def relationship_suggest(j):
    def check(root, label, end=None):
        anchor = find(root, label)
        boundary = find(root, end) if end else None
        if anchor is None or (end and boundary is None):
            return False
        boxes = fields(root)
        if not boxes:
            return False
        low = centre(boxes[0] if end else boxes[-1])[1]
        high = centre(boundary)[1] if end else float("inf")
        return any(n.get("text") == "Suggest" and low < centre(n)[1] < high
                   for n in root.iter("node"))

    root = j.screen()
    require(check(root, "Who are they to you now?", "Talks to you like"), "Missing bond Suggest")
    if not check(root, "How you met"):
        x, y = centre(root.find("node"))
        j.shell(f"input swipe {x} {y * 3 // 2} {x} {y // 2} 300")
        require(check(j.screen(), "How you met"), "Missing meeting Suggest")
