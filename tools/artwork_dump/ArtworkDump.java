package tools;

import Model.CardsLists.Card;
import Model.Database.Database;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Writes the artwork order the Desktop uses, one line per artwork: {@code passcode,artworkNumber,imageId,konamiId}
 * (konamiId empty when unknown), sorted by passcode then artwork number. The phone's card database is tested against
 * this file (docs/spec/mobile-card-database.md, "Artwork parity"). Run it once from IntelliJ (main method) with the
 * Desktop's real Database folder in place; argument 1 = output path (default: ArtworkOrder.csv in the working folder).
 * Not compiled by the assistant (needs the Desktop's classpath).
 */
public final class ArtworkDump {
    private ArtworkDump() {
    }

    public static void main(String[] arguments) throws Exception {
        Path output = Paths.get(arguments.length > 0 ? arguments[0] : "ArtworkOrder.csv");
        List<Card> cards = new ArrayList<>(Database.getAllCardsList().values());
        cards.sort(Comparator
                .comparingLong((Card card) -> Long.parseLong(card.getPassCode()))
                .thenComparingInt(card -> Integer.parseInt(card.getArtNumber())));
        try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            for (Card card : cards) {
                String konamiId = card.getKonamiId() == null ? "" : card.getKonamiId();
                writer.write(card.getPassCode() + "," + card.getArtNumber() + "," + card.getImagePath() + "," + konamiId);
                writer.newLine();
            }
        }
        System.out.println(cards.size() + " artworks written to " + output.toAbsolutePath());
    }
}
