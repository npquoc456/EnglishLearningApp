package com.example.englishlearningsoftware;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public class FlashcardDbHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "flashcards.db";
    private static final int DATABASE_VERSION = 2;

    public static final String TABLE_FLASHCARDS = "flashcards";
    public static final String KEY_ID = "_id";
    public static final String KEY_WORD = "word";
    public static final String KEY_TYPE = "type";
    public static final String KEY_MEANING = "meaning";
    public static final String KEY_EXAMPLE = "example";
    public static final String KEY_CLOUD_ID = "cloud_id";

    public FlashcardDbHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String CREATE_TABLE = "CREATE TABLE " + TABLE_FLASHCARDS + " ("
                + KEY_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + KEY_WORD + " TEXT NOT NULL, "
                + KEY_TYPE + " TEXT, "
                + KEY_MEANING + " TEXT NOT NULL, "
                + KEY_EXAMPLE + " TEXT, "
                + KEY_CLOUD_ID + " TEXT"
                + ");";

        db.execSQL(CREATE_TABLE);

        chenTuBanDau(db, "Vocabulary", "Noun", "Từ vựng", "Expanding your vocabulary is essential for learning English.");
        chenTuBanDau(db, "Resilience", "Noun", "Sự kiên cường, khả năng phục hồi", "She showed great resilience in overcoming challenges.");
        chenTuBanDau(db, "Diligent", "Adjective", "Chăm chỉ, siêng năng", "Diligent students usually achieve good results.");
        chenTuBanDau(db, "Fluency", "Noun", "Sự trôi chảy, lưu loát", "He speaks English with native fluency.");
        chenTuBanDau(db, "Ponder", "Verb", "Suy ngẫm, trầm ngâm", "Take time to ponder before answering difficult questions.");
    }

    private void chenTuBanDau(SQLiteDatabase db, String word, String type, String meaning, String example) {
        ContentValues values = new ContentValues();
        values.put(KEY_WORD, word);
        values.put(KEY_TYPE, type);
        values.put(KEY_MEANING, meaning);
        values.put(KEY_EXAMPLE, example);
        db.insert(TABLE_FLASHCARDS, null, values);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE " + TABLE_FLASHCARDS + " ADD COLUMN " + KEY_CLOUD_ID + " TEXT;");
        }
    }

    public long addFlashcard(Flashcard card) {
        SQLiteDatabase db = this.getWritableDatabase();

        ContentValues values = new ContentValues();
        values.put(KEY_WORD, card.getWord());
        values.put(KEY_TYPE, card.getType());
        values.put(KEY_MEANING, card.getMeaning());
        values.put(KEY_EXAMPLE, card.getExample());
        values.put(KEY_CLOUD_ID, card.getCloudId());

        long id = db.insert(TABLE_FLASHCARDS, null, values);
        db.close();
        return id;
    }

    public void updateCloudId(int localId, String cloudId) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(KEY_CLOUD_ID, cloudId);
        db.update(TABLE_FLASHCARDS, values, KEY_ID + " = ?", new String[]{String.valueOf(localId)});
        db.close();
    }

    public void replaceAllFromCloud(List<Flashcard> cards) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_FLASHCARDS, null, null);
            for (int i = cards.size() - 1; i >= 0; i--) {
                Flashcard card = cards.get(i);
                ContentValues values = new ContentValues();
                values.put(KEY_WORD, card.getWord());
                values.put(KEY_TYPE, card.getType());
                values.put(KEY_MEANING, card.getMeaning());
                values.put(KEY_EXAMPLE, card.getExample());
                values.put(KEY_CLOUD_ID, card.getCloudId());
                db.insert(TABLE_FLASHCARDS, null, values);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            db.close();
        }
    }

    public List<Flashcard> getAllFlashcards() {
        List<Flashcard> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();

        String selectQuery = "SELECT * FROM " + TABLE_FLASHCARDS + " ORDER BY " + KEY_ID + " DESC";
        Cursor cursor = db.rawQuery(selectQuery, null);

        if (cursor != null && cursor.moveToFirst()) {
            do {
                int idIndex = cursor.getColumnIndex(KEY_ID);
                int wordIndex = cursor.getColumnIndex(KEY_WORD);
                int typeIndex = cursor.getColumnIndex(KEY_TYPE);
                int meaningIndex = cursor.getColumnIndex(KEY_MEANING);
                int exampleIndex = cursor.getColumnIndex(KEY_EXAMPLE);
                int cloudIdIndex = cursor.getColumnIndex(KEY_CLOUD_ID);

                int id = cursor.getInt(idIndex);
                String word = cursor.getString(wordIndex);
                String type = cursor.getString(typeIndex);
                String meaning = cursor.getString(meaningIndex);
                String example = cursor.getString(exampleIndex);

                Flashcard card = new Flashcard(id, word, type, meaning, example);
                if (cloudIdIndex >= 0) {
                    card.setCloudId(cursor.getString(cloudIdIndex));
                }
                list.add(card);
            } while (cursor.moveToNext());
            cursor.close();
        }

        db.close();
        return list;
    }

    public boolean deleteFlashcard(int id) {
        SQLiteDatabase db = this.getWritableDatabase();
        int rowsDeleted = db.delete(TABLE_FLASHCARDS, KEY_ID + " = ?", new String[]{String.valueOf(id)});
        db.close();
        return rowsDeleted > 0;
    }
}
