package com.example.englishlearningsoftware;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class FlashcardActivity extends AppCompatActivity {
    public static final String EXTRA_DECK_NAME = "deck_name";
    public static final String EXTRA_FOCUS_WORDS = "focus_words";

    private FlashcardDbHelper dbHelper;

    private List<Flashcard> flashcardList = new ArrayList<>();

    private FlashcardAdapter adapter;

    private int currentIndex = 0;

    private FrameLayout cardContainer;
    private LinearLayout layoutCardFront;
    private LinearLayout layoutCardBack;
    private TextView tvCardWord;
    private TextView tvCardType;
    private TextView tvCardMeaning;
    private TextView tvCardExample;
    private TextView tvCardCounter;
    private Button btnPrevCard;
    private Button btnNextCard;
    private Button btnBackHome;
    private Button btnToggleAddForm;
    private Button btnOpenAnalytics;
    private Button btnCardForgot;
    private Button btnCardRemembered;
    private Button btnSpeakCard;
    private Button btnAiEnrichWord;
    private TextToSpeech tts;
    private boolean ttsReady;
    private String activeDeckName;
    private ArrayList<String> focusWords;
    private long cardShownAtMs;
    private final JSONArray pendingSessionItems = new JSONArray();

    private EditText etNewWord;
    private EditText etNewType;
    private EditText etNewMeaning;
    private EditText etNewExample;
    private Button btnSaveWord;

    private ListView lvFlashcards;
    private boolean isCloudMode;
    private CloudApi cloudApi;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_flashcard);
        androidx.core.view.WindowInsetsControllerCompat controller =
                new androidx.core.view.WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);

        dbHelper = new FlashcardDbHelper(this);
        cloudApi = new CloudApi();
        isCloudMode = !getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false)
                && SessionStore.isSignedIn(this);
        activeDeckName = getIntent().getStringExtra(EXTRA_DECK_NAME);
        focusWords = getIntent().getStringArrayListExtra(EXTRA_FOCUS_WORDS);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(Locale.ENGLISH);
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });

        anhXaView();

        loadDataTuDatabase();

        if (isCloudMode && activeDeckName == null && (focusWords == null || focusWords.isEmpty())) {
            syncFlashcardsFromCloud();
        }

        xuLyLatThe();

        xuLyChuyenThe();

        xuLyFormThemTu();

        xuLyClickListView();

        xuLyLongClickXoaTu();

        btnBackHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        final View root = findViewById(R.id.flashcardRoot);
        final int padTop = root.getPaddingTop();
        final int padBottom = root.getPaddingBottom();
        final int padLeft = root.getPaddingLeft();
        final int padRight = root.getPaddingRight();
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,
                new androidx.core.view.OnApplyWindowInsetsListener() {
                    @Override
                    public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(View view,
                            androidx.core.view.WindowInsetsCompat insets) {
                        androidx.core.graphics.Insets bars = insets.getInsets(
                                androidx.core.view.WindowInsetsCompat.Type.systemBars());
                        int keyboardBottom = insets.getInsets(
                                androidx.core.view.WindowInsetsCompat.Type.ime()).bottom;
                        view.setPadding(padLeft + bars.left, padTop + bars.top,
                                padRight + bars.right, padBottom + Math.max(bars.bottom, keyboardBottom));
                        return insets;
                    }
                });
        androidx.core.view.ViewCompat.requestApplyInsets(root);
    }

    private void anhXaView() {
        cardContainer = findViewById(R.id.cardContainer);
        layoutCardFront = findViewById(R.id.layoutCardFront);
        layoutCardBack = findViewById(R.id.layoutCardBack);
        tvCardWord = findViewById(R.id.tvCardWord);
        tvCardType = findViewById(R.id.tvCardType);
        tvCardMeaning = findViewById(R.id.tvCardMeaning);
        tvCardExample = findViewById(R.id.tvCardExample);
        tvCardCounter = findViewById(R.id.tvCardCounter);
        btnPrevCard = findViewById(R.id.btnPrevCard);
        btnNextCard = findViewById(R.id.btnNextCard);
        btnBackHome = findViewById(R.id.btnBackHome);
        btnToggleAddForm = findViewById(R.id.btnToggleAddForm);
        btnOpenAnalytics = findViewById(R.id.btnOpenAnalytics);
        btnCardForgot = findViewById(R.id.btnCardForgot);
        btnCardRemembered = findViewById(R.id.btnCardRemembered);
        btnSpeakCard = findViewById(R.id.btnSpeakCard);
        btnAiEnrichWord = findViewById(R.id.btnAiEnrichWord);

        btnSpeakCard.setOnClickListener(v -> {
            if (ttsReady && !flashcardList.isEmpty() && currentIndex < flashcardList.size()) {
                tts.speak(flashcardList.get(currentIndex).getWord(), TextToSpeech.QUEUE_FLUSH, null, "flashcard_word");
            }
        });

        btnAiEnrichWord.setOnClickListener(v -> enrichWordWithAi());

        btnOpenAnalytics.setOnClickListener(v -> {
            btnOpenAnalytics.setEnabled(false);
            flushPracticeSession(() -> runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                btnOpenAnalytics.setEnabled(true);
                startActivity(new Intent(this, AnalyticsActivity.class).putExtras(getIntent()));
            }));
        });
        btnCardForgot.setOnClickListener(v -> recordCardReview(false));
        btnCardRemembered.setOnClickListener(v -> recordCardReview(true));

        etNewWord = findViewById(R.id.etNewWord);
        etNewType = findViewById(R.id.etNewType);
        etNewMeaning = findViewById(R.id.etNewMeaning);
        etNewExample = findViewById(R.id.etNewExample);
        btnSaveWord = findViewById(R.id.btnSaveWord);

        lvFlashcards = findViewById(R.id.lvFlashcards);
    }

    private void loadDataTuDatabase() {
        flashcardList.clear();
        if (activeDeckName != null && !activeDeckName.isEmpty()) {
            flashcardList.addAll(VocabularyDecks.getDeck(activeDeckName));
        } else if (focusWords != null && !focusWords.isEmpty()) {
            Set<String> target = new HashSet<>();
            for (String w : focusWords) {
                target.add(w.trim().toLowerCase(Locale.ROOT));
            }
            for (Flashcard card : dbHelper.getAllFlashcards()) {
                if (card.getWord() != null && target.contains(card.getWord().trim().toLowerCase(Locale.ROOT))) {
                    flashcardList.add(card);
                }
            }
            if (flashcardList.isEmpty()) {
                for (Flashcard card : VocabularyDecks.allCuratedWords()) {
                    if (card.getWord() != null && target.contains(card.getWord().trim().toLowerCase(Locale.ROOT))) {
                        flashcardList.add(card);
                    }
                }
            }
            if (flashcardList.isEmpty()) {
                flashcardList.addAll(dbHelper.getAllFlashcards());
            }
        } else {
            flashcardList.addAll(dbHelper.getAllFlashcards());
        }

        if (adapter == null) {
            adapter = new FlashcardAdapter(this, R.layout.item_flashcard, flashcardList);
            lvFlashcards.setAdapter(adapter);
        } else {
            adapter.notifyDataSetChanged();
        }

        if (!flashcardList.isEmpty()) {
            if (currentIndex >= flashcardList.size()) {
                currentIndex = 0;
            }
            hienThiTheTo(currentIndex);
        } else {
            tvCardWord.setText("Chưa có từ nào");
            tvCardType.setText("");
            tvCardMeaning.setText("Bấm '+ Thêm từ' ở trên để thêm từ mới");
            tvCardExample.setText("");
            tvCardCounter.setText("0 / 0");
        }
    }

    private void hienThiTheTo(int index) {
        if (index < 0 || index >= flashcardList.size()) return;

        Flashcard card = flashcardList.get(index);
        tvCardWord.setText(card.getWord());

        if (card.getType() != null && !card.getType().trim().isEmpty()) {
            tvCardType.setVisibility(View.VISIBLE);
            tvCardType.setText("(" + card.getType() + ")");
        } else {
            tvCardType.setVisibility(View.GONE);
        }

        tvCardMeaning.setText(card.getMeaning());

        if (card.getExample() != null && !card.getExample().trim().isEmpty()) {
            tvCardExample.setVisibility(View.VISIBLE);
            tvCardExample.setText("Ví dụ: " + card.getExample());
        } else {
            tvCardExample.setVisibility(View.GONE);
        }

        tvCardCounter.setText("Thẻ " + (index + 1) + " / " + flashcardList.size());

        layoutCardFront.setVisibility(View.VISIBLE);
        layoutCardBack.setVisibility(View.GONE);
        cardShownAtMs = SystemClock.elapsedRealtime();
    }

    private void recordCardReview(boolean isCorrect) {
        if (flashcardList.isEmpty() || currentIndex < 0 || currentIndex >= flashcardList.size()) {
            return;
        }
        Flashcard card = flashcardList.get(currentIndex);
        long elapsedMs = cardShownAtMs > 0 ? (SystemClock.elapsedRealtime() - cardShownAtMs) : 1000L;
        if (elapsedMs < 50L) elapsedMs = 50L;
        try {
            JSONObject entry = new JSONObject();
            entry.put("word", card.getWord());
            entry.put("meaning", card.getMeaning() == null ? "" : card.getMeaning());
            entry.put("isCorrect", isCorrect);
            entry.put("responseTimeMs", elapsedMs);
            pendingSessionItems.put(entry);
        } catch (JSONException ignored) {
        }

        if (pendingSessionItems.length() >= 5) {
            flushPracticeSession(null);
        }
        currentIndex = (currentIndex + 1) % flashcardList.size();
        hienThiTheTo(currentIndex);
    }

    private void flushPracticeSession(Runnable onComplete) {
        if (!isCloudMode || pendingSessionItems.length() == 0) {
            if (onComplete != null) onComplete.run();
            return;
        }
        JSONArray batch = new JSONArray();
        for (int i = 0; i < pendingSessionItems.length(); i++) {
            batch.put(pendingSessionItems.opt(i));
        }
        while (pendingSessionItems.length() > 0) {
            pendingSessionItems.remove(0);
        }
        SessionStore.withFreshToken(this, idToken -> cloudApi.submitFlashcardSession(idToken, batch,
                new CloudApi.JsonCallback() {
                    @Override
                    public void onSuccess(JSONObject body) {
                        if (onComplete != null) onComplete.run();
                    }

                    @Override
                    public void onError(int code, String message) {
                        if (onComplete != null) onComplete.run();
                    }
                }));
    }

    @Override
    protected void onStop() {
        flushPracticeSession(null);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    private void enrichWordWithAi() {
        if (!isCloudMode) {
            Toast.makeText(this, "Vui lòng đăng nhập AWS để dùng AI điền tự động.", Toast.LENGTH_SHORT).show();
            return;
        }
        String word = etNewWord.getText().toString().trim();
        if (word.isEmpty()) {
            Toast.makeText(this, "Hãy nhập từ tiếng Anh trước.", Toast.LENGTH_SHORT).show();
            return;
        }
        btnAiEnrichWord.setEnabled(false);
        btnAiEnrichWord.setText("Đang tra cứu bằng AI…");
        SessionStore.withFreshToken(this, idToken -> cloudApi.enrichFlashcard(idToken, word,
                new CloudApi.JsonCallback() {
                    @Override
                    public void onSuccess(JSONObject body) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            btnAiEnrichWord.setEnabled(true);
                            btnAiEnrichWord.setText("✨ AI điền tự động (loại từ, nghĩa, ví dụ)");
                            etNewType.setText(body.optString("type", ""));
                            etNewMeaning.setText(body.optString("meaning", ""));
                            etNewExample.setText(body.optString("example", ""));
                        });
                    }

                    @Override
                    public void onError(int code, String message) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            btnAiEnrichWord.setEnabled(true);
                            btnAiEnrichWord.setText("✨ AI điền tự động (loại từ, nghĩa, ví dụ)");
                            Toast.makeText(FlashcardActivity.this, "Lỗi AI: " + message, Toast.LENGTH_SHORT).show();
                        });
                    }
                }));
    }

    private void xuLyLatThe() {
        cardContainer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (flashcardList.isEmpty()) return;

                if (layoutCardFront.getVisibility() == View.VISIBLE) {
                    layoutCardFront.setVisibility(View.GONE);
                    layoutCardBack.setVisibility(View.VISIBLE);
                } else {
                    layoutCardBack.setVisibility(View.GONE);
                    layoutCardFront.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void xuLyChuyenThe() {

        btnPrevCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (flashcardList.isEmpty()) return;

                if (currentIndex > 0) {
                    currentIndex--;
                } else {
                    currentIndex = flashcardList.size() - 1;
                }
                hienThiTheTo(currentIndex);
            }
        });

        btnNextCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (flashcardList.isEmpty()) return;

                if (currentIndex < flashcardList.size() - 1) {
                    currentIndex++;
                } else {
                    currentIndex = 0;
                }
                hienThiTheTo(currentIndex);
            }
        });
    }

    private void xuLyFormThemTu() {

        btnToggleAddForm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAddFormVisible(findViewById(R.id.addFormScroll).getVisibility() != View.VISIBLE);
            }
        });

        btnSaveWord.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String word = etNewWord.getText().toString().trim();
                String type = etNewType.getText().toString().trim();
                String meaning = etNewMeaning.getText().toString().trim();
                String example = etNewExample.getText().toString().trim();

                if (word.isEmpty() || meaning.isEmpty()) {
                    Toast.makeText(FlashcardActivity.this, "Vui lòng nhập ít nhất Từ vựng và Nghĩa!", Toast.LENGTH_SHORT).show();
                    return;
                }

                Flashcard newCard = new Flashcard(word, type, meaning, example);
                long id = dbHelper.addFlashcard(newCard);

                if (id > 0) {
                    Toast.makeText(FlashcardActivity.this, "Đã lưu từ '" + word + "'", Toast.LENGTH_SHORT).show();
                    if (isCloudMode) {
                        final int localId = (int) id;
                        cloudApi.createFlashcard(SessionStore.getIdToken(FlashcardActivity.this),
                                word, type, meaning, example, new CloudApi.JsonCallback() {
                                    @Override
                                    public void onSuccess(JSONObject body) {
                                        String cloudId = body.optString("id", "");
                                        if (!cloudId.isEmpty()) {
                                            dbHelper.updateCloudId(localId, cloudId);
                                            runOnUiThread(() -> {
                                                if (!isDestroyed() && !isFinishing()) {
                                                    loadDataTuDatabase();
                                                }
                                            });
                                        }
                                    }

                                    @Override
                                    public void onError(int code, String message) {
                                    }
                                });
                    }

                    etNewWord.setText("");
                    etNewType.setText("");
                    etNewMeaning.setText("");
                    etNewExample.setText("");

                    setAddFormVisible(false);

                    loadDataTuDatabase();
                    currentIndex = 0;
                    hienThiTheTo(currentIndex);
                } else {
                    Toast.makeText(FlashcardActivity.this, "Không thể lưu từ. Vui lòng thử lại.", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void setAddFormVisible(boolean visible) {
        // Give the add form the full available height while the keyboard is open.
        findViewById(R.id.addFormScroll).setVisibility(visible ? View.VISIBLE : View.GONE);
        for (int id : new int[]{R.id.cardContainer, R.id.cardNavigation,
                R.id.savedWordsHeader, R.id.lvFlashcards}) {
            findViewById(id).setVisibility(visible ? View.GONE : View.VISIBLE);
        }
        btnToggleAddForm.setText(visible ? "Đóng" : "+ Thêm từ");
        if (visible) {
            etNewWord.requestFocus();
        } else {
            new androidx.core.view.WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView())
                    .hide(androidx.core.view.WindowInsetsCompat.Type.ime());
        }
    }

    private void xuLyClickListView() {
        lvFlashcards.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                currentIndex = position;
                hienThiTheTo(currentIndex);
            }
        });
    }

    private void xuLyLongClickXoaTu() {
        lvFlashcards.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, final int position, long id) {
                final Flashcard cardCanXoa = flashcardList.get(position);

                new AlertDialog.Builder(FlashcardActivity.this)
                        .setTitle("Xóa từ vựng")
                        .setMessage("Bạn có chắc muốn xóa từ '" + cardCanXoa.getWord() + "' khỏi danh sách không?")
                        .setPositiveButton("Xóa", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {

                                boolean daXoa = dbHelper.deleteFlashcard(cardCanXoa.getId());
                                if (daXoa) {
                                    if (isCloudMode && cardCanXoa.getCloudId() != null
                                            && !cardCanXoa.getCloudId().isEmpty()) {
                                        cloudApi.deleteFlashcard(
                                                SessionStore.getIdToken(FlashcardActivity.this),
                                                cardCanXoa.getCloudId(),
                                                new CloudApi.SimpleCallback() {
                                                    @Override public void onSuccess() {}
                                                    @Override public void onError(int code, String message) {}
                                                });
                                    }
                                    Toast.makeText(FlashcardActivity.this, "Đã xóa từ '" + cardCanXoa.getWord() + "'", Toast.LENGTH_SHORT).show();
                                    loadDataTuDatabase();
                                } else {
                                    Toast.makeText(FlashcardActivity.this, "Xóa thất bại!", Toast.LENGTH_SHORT).show();
                                }
                            }
                        })
                        .setNegativeButton("Hủy", null)
                        .show();

                return true;
            }
        });
    }

    private void syncFlashcardsFromCloud() {
        cloudApi.getFlashcards(SessionStore.getIdToken(this), new CloudApi.JsonCallback() {
            @Override
            public void onSuccess(JSONObject body) {
                JSONArray items = body.optJSONArray("items");
                if (items == null) return;
                List<Flashcard> cloudCards = new ArrayList<>();
                for (int i = 0; i < items.length(); i++) {
                    JSONObject obj = items.optJSONObject(i);
                    if (obj == null) continue;
                    Flashcard card = new Flashcard(
                            obj.optString("word", ""),
                            obj.optString("type", ""),
                            obj.optString("meaning", ""),
                            obj.optString("example", ""));
                    card.setCloudId(obj.optString("id", ""));
                    cloudCards.add(card);
                }
                if (!cloudCards.isEmpty()) {
                    dbHelper.replaceAllFromCloud(cloudCards);
                    runOnUiThread(() -> {
                        if (!isDestroyed() && !isFinishing()) {
                            loadDataTuDatabase();
                        }
                    });
                }
            }

            @Override
            public void onError(int code, String message) {
            }
        });
    }
}
