package com.example.englishlearningsoftware;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class VocabularyDecks {
    public static final String DECK_PLAY_SPORT = "Play sport";
    public static final String DECK_RESTAURANT = "Restaurant";

    private VocabularyDecks() {}

    public static List<Flashcard> getDeck(String deckName) {
        List<Flashcard> list = new ArrayList<>();
        if (DECK_PLAY_SPORT.equals(deckName)) {
            list.add(new Flashcard("Stamina", "Noun", "Sức bền", "Running helps build your stamina."));
            list.add(new Flashcard("Referee", "Noun", "Trọng tài", "The referee blew the whistle to start the match."));
            list.add(new Flashcard("Tournament", "Noun", "Giải đấu", "Our school won the football tournament."));
            list.add(new Flashcard("Opponent", "Noun", "Đối thủ", "She respected her opponent after the final game."));
            list.add(new Flashcard("Warm up", "Verb", "Khởi động", "Always warm up before heavy exercise."));
            list.add(new Flashcard("Scoreboard", "Noun", "Bảng tỉ số", "Everyone looked up at the scoreboard."));
            list.add(new Flashcard("Athlete", "Noun", "Vận động viên", "The young athlete trains every morning."));
            list.add(new Flashcard("Champion", "Noun", "Nhà vô địch", "They celebrated becoming the champion team."));
        } else if (DECK_RESTAURANT.equals(deckName)) {
            list.add(new Flashcard("Appetizer", "Noun", "Món khai vị", "We ordered soup as an appetizer."));
            list.add(new Flashcard("Main course", "Noun", "Món chính", "The grilled salmon is a popular main course."));
            list.add(new Flashcard("Beverage", "Noun", "Đồ uống", "Would you like a hot or cold beverage?"));
            list.add(new Flashcard("Reservation", "Noun", "Sự đặt bàn", "I have a reservation for two at 7 PM."));
            list.add(new Flashcard("Ingredient", "Noun", "Nguyên liệu", "Fresh ingredients make the dish delicious."));
            list.add(new Flashcard("Receipt", "Noun", "Hóa đơn", "Could I have the receipt, please?"));
            list.add(new Flashcard("Dessert", "Noun", "Món tráng miệng", "We shared a chocolate cake for dessert."));
            list.add(new Flashcard("Recommend", "Verb", "Gợi ý, giới thiệu", "What dish do you recommend today?"));
        }
        return list;
    }

    public static List<Flashcard> allCuratedWords() {
        List<Flashcard> all = new ArrayList<>();
        all.addAll(getDeck(DECK_PLAY_SPORT));
        all.addAll(getDeck(DECK_RESTAURANT));
        Collections.shuffle(all);
        return all;
    }
}
