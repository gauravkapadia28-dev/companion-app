from b05_verify import centre, fields, find, require


def voice_suggest(j):
    r = j.screen()
    a, b = fields(r)[-2:]
    end = find(r, "Add more (optional)")
    require(end is not None, "Missing Add more (optional)")
    ys = [
        centre(n)[1]
        for n in r.iter("node")
        if n.get("text") == "Suggest"
    ]
    require(
        any(centre(a)[1] < y < centre(b)[1] for y in ys),
        "Missing emoji Suggest",
    )
    require(
        any(centre(b)[1] < y < centre(end)[1] for y in ys),
        "Missing laugh Suggest",
    )
