from b05_verify import centre, fields, find, require


def sample_suggest(j):
    root = j.screen()

    samples = find(root, "Samples", exact=True)
    require(samples is not None, "Samples label is missing")

    never_call = find(root, "Never call me", exact=True)
    require(never_call is not None, "Never call me section is missing")

    samples_top = centre(samples)[1]
    section_top = centre(never_call)[1]
    require(
        section_top > samples_top,
        "Never call me must appear below Samples",
    )

    samples_fields = [
        n for n in fields(root)
        if samples_top < centre(n)[1] < section_top
    ]
    require(
        len(samples_fields) == 1,
        "Expected one Samples edit box between Samples and Never call me",
    )
    box_bottom = centre(samples_fields[0])[1]

    suggests = [
        n for n in root.iter("node")
        if find(n, "Suggest", exact=True) is n
    ]
    for node in suggests:
        y = centre(node)[1]
        if box_bottom < y < section_top:
            return node

    require(False, "No Suggest node between the Samples edit box and Never call me")
