"""
Checks labels.json (classifier labels, "Name-ID") against the Desktop's cardinfo.json (YGOPRODeck).
Usage:  python label_check.py labels.json cardinfo.json
Prints a short report; paste it back into the conversation. Reads only, writes nothing.
"""
import json
import sys
from collections import defaultdict


def main():
    labels = json.load(open(sys.argv[1], encoding="utf-8"))
    cards = json.load(open(sys.argv[2], encoding="utf-8"))["data"]
    main_ids = {}
    alternate_image_ids = {}
    for card in cards:
        main_ids[card["id"]] = card["name"]
        for position, image in enumerate(card.get("card_images", []), start=1):
            if image["id"] != card["id"]:
                alternate_image_ids[image["id"]] = (card["id"], position)
    labels_by_id = defaultdict(list)
    for label in labels:
        name, _, raw_id = label.rpartition("-")
        labels_by_id[int(raw_id)].append(label)
    as_main = [i for i in labels_by_id if i in main_ids]
    as_alternate = [i for i in labels_by_id if i not in main_ids and i in alternate_image_ids]
    unknown = [i for i in labels_by_id if i not in main_ids and i not in alternate_image_ids]
    cards_without_label = [i for i in main_ids if i not in labels_by_id]
    with_alternates = [c for c in cards if len(c.get("card_images", [])) > 1]
    print(f"labels: {len(labels)}  distinct ids: {len(labels_by_id)}")
    print(f"cardinfo cards: {len(cards)}  cards with several artworks: {len(with_alternates)}")
    print(f"label id = card main id: {len(as_main)}")
    print(f"label id = an ALTERNATE artwork image id (not a main id): {len(as_alternate)}")
    print(f"label id unknown to cardinfo: {len(unknown)}  e.g. {[labels_by_id[i][0] for i in unknown[:5]]}")
    print(f"cardinfo cards with no label: {len(cards_without_label)}  e.g. {cards_without_label[:5]}")
    print("ids with several labels:")
    for card_id, found in labels_by_id.items():
        if len(found) > 1:
            print(f"  {card_id}: {found}")
    print("sample alternate-artwork labels:", [labels_by_id[i][0] for i in as_alternate[:5]])


main()
