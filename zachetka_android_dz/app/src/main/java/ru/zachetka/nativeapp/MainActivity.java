package ru.zachetka.nativeapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.content.res.ColorStateList;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.Log;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.io.IOException;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.time.YearMonth;
import java.time.format.TextStyle;

public final class MainActivity extends Activity {
    private static final String TAG = "ZachetkaNative";
    private static final int BLUE = Color.rgb(11, 94, 215);
    private static final int INK = Color.rgb(23, 43, 77);
    private static final int MUTED = Color.rgb(100, 116, 139);
    private static final int CANVAS = Color.rgb(234, 240, 248);
    private static final int WHITE = Color.WHITE;
    private static final int GREEN = Color.rgb(21, 128, 61);
    private static final int RED = Color.rgb(185, 28, 28);
    private static final int REQUEST_DOCUMENT = 4101;
    private static final int REQUEST_CAMERA = 4102;
    private static final String STATE_PENDING_CAMERA_URI = "pending_camera_uri";
    private static final String STATE_PENDING_DOCUMENT_INDEX = "pending_document_index";
    private static final long MAX_DOCUMENT_SIZE = 20L * 1024L * 1024L;
    private static final String[] DOCUMENT_TITLES = {
            "Паспорт",
            "СНИЛС",
            "Аккаунт MAX",
            "Выписка из диспансеров",
            "Справка об отсутствии справок",
            "Справка об обучении",
            "Согласие на обработку данных",
            "Выписка из зачётной книжки",
            "Справка об отсутствии задолженности"
    };
    private static final String[] DOCUMENT_DETAILS = {
            "Все страницы",
            "Страховой номер",
            "Подтверждение учётной записи",
            "Заключения специалистов",
            "Подписанный экземпляр",
            "Текущий семестр",
            "Подписанный экземпляр",
            "Все дисциплины",
            "По месту обучения"
    };

    private QuestionDatabase database;
    private int selectedSemester = 1;
    private String searchQuery = "";
    private String screen = "home";
    private QuestionDatabase.Subject selectedSubject;
    private List<QuestionDatabase.Question> questions = new ArrayList<>();
    private int questionIndex;
    private int correctAnswers;
    private int selectedAnswerIndex = -1;
    private LinearLayout subjectList;
    private List<Integer> selectedAnswers = new ArrayList<>();
    private List<QuestionDatabase.Question> wrongQuestions = new ArrayList<>();
    private long quizSessionId = -1;
    private String quizMode = "practice";
    private String quizFilter = "all";
    private boolean showExplanations = true;
    private boolean showAnswerReview;
    private String demoPassword = "Сессия2026!";
    private int pendingDocumentIndex = -1;
    private Uri pendingCameraUri;
    private int selectedBirthDay = 1;
    private YearMonth birthMonth = YearMonth.of(1, 1);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingDocumentIndex = savedInstanceState.getInt(STATE_PENDING_DOCUMENT_INDEX, -1);
            String savedCameraUri = savedInstanceState.getString(STATE_PENDING_CAMERA_URI);
            if (savedCameraUri != null) {
                pendingCameraUri = Uri.parse(savedCameraUri);
            }
        }
        getWindow().setStatusBarColor(CANVAS);
        getWindow().setNavigationBarColor(CANVAS);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );
        showExplanations = getSharedPreferences("student_profile", MODE_PRIVATE)
                .getBoolean("show_explanations", true);
        database = new QuestionDatabase(this);
        try {
            database.open();
            showApplicationStep(
                    getSharedPreferences("application_state", MODE_PRIVATE)
                            .getString("step", "formalities")
            );
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to initialize the question database", exception);
            showDatabaseError();
        }
    }

    private SharedPreferences applicationState() {
        return getSharedPreferences("application_state", MODE_PRIVATE);
    }

    private void saveApplicationStep(String step) {
        applicationState().edit().putString("step", step).apply();
        showApplicationStep(step);
    }

    private void showApplicationStep(String step) {
        switch (step) {
            case "documents":
                showDocuments();
                break;
            case "phone":
                showPhoneConfirmation();
                break;
            case "manualPhone":
                showManualPhoneEntry();
                break;
            case "birthDate":
                showBirthDate();
                break;
            case "password":
                showPasswordSetup();
                break;
            case "agreement":
                showAgreement();
                break;
            case "status":
                showApplicationStatus();
                break;
            case "main":
                openHome();
                break;
            case "directAccess":
                showDirectAccess();
                break;
            default:
                showFormalities();
                break;
        }
    }

    private LinearLayout applicationPage() {
        LinearLayout page = page();
        page.setBackgroundColor(WHITE);
        return page;
    }

    private EditText applicationField(String value, int inputType) {
        EditText field = editorField("", value);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setTextSize(15);
        return field;
    }

    private void addApplicationField(LinearLayout page, String title, EditText field) {
        page.addView(label(title, 13, MUTED, false));
        page.addView(space(6));
        page.addView(field, matchWrap());
        page.addView(space(18));
    }

    private void showFormalities() {
        screen = "formalities";
        SharedPreferences profile = getSharedPreferences("student_profile", MODE_PRIVATE);
        LinearLayout page = applicationPage();
        page.addView(space(32));
        page.addView(label("Сначала формальности", 27, INK, true));
        page.addView(space(20));
        TextView subtitle = label("Заявление на доступ к заданиям", 14, MUTED, false);
        subtitle.setGravity(Gravity.CENTER);
        page.addView(subtitle, matchWrap());
        page.addView(space(36));

        EditText name = applicationField(
                profile.getString("student_name", "Студент Обыкновенный"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS
        );
        EditText group = applicationField(
                applicationState().getString("group", "АС-23-04"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        );
        EditText email = applicationField(
                applicationState().getString("email", "student@example.com"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        );
        addApplicationField(page, "Как к вам обращаться", name);
        addApplicationField(page, "Группа", group);
        addApplicationField(page, "Электронная почта", email);

        page.addView(button("Подать заявление", BLUE, WHITE, () -> {
            String studentName = name.getText().toString().trim();
            String studentGroup = group.getText().toString().trim();
            String studentEmail = email.getText().toString().trim();
            if (studentName.isEmpty()) {
                name.setError("Укажите имя");
            } else if (studentGroup.isEmpty()) {
                group.setError("Укажите группу");
            } else if (!Patterns.EMAIL_ADDRESS.matcher(studentEmail).matches()) {
                email.setError("Проверьте адрес почты");
            } else {
                profile.edit().putString("student_name", studentName).apply();
                applicationState().edit()
                        .putString("group", studentGroup)
                        .putString("email", studentEmail)
                        .apply();
                showAccessOffer(
                        "Регистрация без согласований",
                        "registration",
                        () -> saveApplicationStep("documents")
                );
            }
        }), matchWrap());
        page.addView(space(18));
        addPremiumCard(
                page,
                "Регистрация без согласований",
                demoPriceDetail("registration"),
                () -> {
                    applicationState().edit().putString("access_return", "formalities").apply();
                    saveApplicationStep("directAccess");
                }
        );
        setContentView(scrollPage(page));
    }

    private void showDirectAccess() {
        screen = "directAccess";
        LinearLayout page = applicationPage();
        page.addView(button("‹   Назад", WHITE, BLUE, () -> {
            if ("profile".equals(applicationState().getString("access_return", "formalities"))) {
                showProfile();
            } else {
                saveApplicationStep("formalities");
            }
        }));
        page.addView(space(24));
        page.addView(label("Прямой доступ", 27, INK, true));
        page.addView(space(24));
        TextView price = label(getDemoPrice("direct_access") + " ₽ / месяц", 30, BLUE, true);
        page.addView(price);
        page.addView(space(20));
        addAccessFeature(page, "Регистрация без ожидания", "Доступ сразу после подключения");
        addAccessFeature(page, "Все дисциплины", "Лабораторные работы и экзамены");
        addAccessFeature(page, "Подробный разбор", "Объяснения к каждому ответу");
        addAccessFeature(page, "Настройки профиля", "Ручной ввод телефона и даты");
        page.addView(space(20));
        page.addView(button("Оформить подписку", BLUE, WHITE, () -> showAccessOffer(
                "Прямой доступ",
                "direct_access",
                () -> saveApplicationStep("documents")
        )), matchWrap());
        page.addView(space(12));
        page.addView(label(
                "Демонстрационная версия: реальные платежи и передача данных не выполняются.",
                12,
                MUTED,
                false
        ));
        setContentView(scrollPage(page));
    }

    private void addAccessFeature(LinearLayout page, String title, String detail) {
        page.addView(space(12));
        page.addView(label(title + "   ›", 16, INK, true));
        page.addView(space(4));
        page.addView(label(detail, 13, MUTED, false));
        page.addView(space(12));
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(217, 226, 239));
        page.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
        ));
    }

    private void addPremiumCard(LinearLayout page, String title, String detail, Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundRect(BLUE, 0, 10));
        card.addView(label(title, 15, WHITE, true));
        card.addView(space(5));
        card.addView(label(detail, 12, WHITE, false));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(view -> action.run());
        page.addView(card, matchWrap());
    }

    private void showAccessOffer(String offer, String priceKey, Runnable continueAction) {
        Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(18), dp(20), dp(20));
        card.setBackground(roundRect(WHITE, 0, 16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label("Прямой доступ", 12, BLUE, false),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = label("×", 26, INK, false);
        close.setGravity(Gravity.CENTER);
        close.setClickable(true);
        close.setFocusable(true);
        close.setOnClickListener(view -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(36), dp(36)));
        card.addView(header, matchWrap());
        card.addView(space(18));
        card.addView(label(offer, 23, INK, true));
        card.addView(space(18));
        card.addView(label(getDemoPrice(priceKey) + " ₽ / месяц", 27, BLUE, true));
        card.addView(space(5));
        card.addView(label("Случайная демонстрационная цена · без списания", 12, MUTED, false));
        card.addView(space(18));
        TextView subscribe = button("Подключить доступ", BLUE, WHITE, () ->
                Toast.makeText(this, "Оплата в демонстрационной версии отключена.",
                        Toast.LENGTH_SHORT).show());
        card.addView(subscribe, matchWrap());
        card.addView(space(10));
        card.addView(button("Продолжить", WHITE, BLUE, () -> {
            dialog.dismiss();
            continueAction.run();
        }), matchWrap());

        dialog.setContentView(card);
        dialog.setCancelable(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min(dp(400), getResources().getDisplayMetrics().widthPixels - dp(32));
            dialog.getWindow().setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private int getDemoPrice(String offerKey) {
        String key = "demo_price_" + offerKey;
        SharedPreferences state = applicationState();
        int savedPrice = state.getInt(key, 0);
        if (savedPrice >= 100 && savedPrice <= 400) {
            return savedPrice;
        }
        int randomPrice = ThreadLocalRandom.current().nextInt(100, 401);
        state.edit().putInt(key, randomPrice).apply();
        return randomPrice;
    }

    private String demoPriceDetail(String offerKey) {
        return getDemoPrice(offerKey) + " ₽ / месяц · подключить";
    }

    private void showDocuments() {
        screen = "documents";
        LinearLayout page = applicationPage();
        page.addView(button("‹   Назад", WHITE, BLUE, () -> saveApplicationStep("formalities")));
        page.addView(space(24));
        page.addView(label("Пакет документов", 27, INK, true));
        page.addView(space(8));
        page.addView(label("Приложения к заявлению", 14, MUTED, false));
        page.addView(space(18));

        for (int i = 0; i < DOCUMENT_TITLES.length; i++) {
            final int documentIndex = i;
            String uri = applicationState().getString("document_" + i, null);
            String description = uri == null
                    ? DOCUMENT_DETAILS[i]
                    : "Документ прикреплён · " + getDocumentDisplayName(Uri.parse(uri));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(12), 0, dp(12));
            LinearLayout text = new LinearLayout(this);
            text.setOrientation(LinearLayout.VERTICAL);
            text.addView(label(DOCUMENT_TITLES[i], 15, INK, true));
            text.addView(space(4));
            text.addView(label(description, 12, MUTED, false));
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(button(uri == null ? "Прикрепить" : "Заменить", WHITE, BLUE,
                    () -> showAttachmentOptions(documentIndex)));
            page.addView(row, matchWrap());
            View divider = new View(this);
            divider.setBackgroundColor(Color.rgb(217, 226, 239));
            page.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(1)
            ));
        }
        page.addView(space(20));
        page.addView(button("Продолжить без приложений", BLUE, WHITE, () -> showAccessOffer(
                "Пропустить проверку документов",
                "documents",
                () -> saveApplicationStep("phone")
        )), matchWrap());
        page.addView(space(14));
        addPremiumCard(
                page,
                "Пропустить проверку документов",
                demoPriceDetail("documents"),
                () -> showAccessOffer(
                        "Пропустить проверку документов",
                        "documents",
                        () -> saveApplicationStep("phone")
                )
        );
        page.addView(space(12));
        page.addView(label(
                "Выбранные файлы остаются на устройстве и не отправляются в сеть.",
                12,
                MUTED,
                false
        ));
        setContentView(scrollPage(page));
    }

    private void showAttachmentOptions(int documentIndex) {
        pendingDocumentIndex = documentIndex;
        new AlertDialog.Builder(this)
                .setTitle(DOCUMENT_TITLES[documentIndex])
                .setItems(new String[]{"Выбрать файл", "Сделать фото"}, (dialog, which) -> {
                    if (which == 0) {
                        openDocumentPicker();
                    } else {
                        openCamera();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void openCamera() {
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pendingCameraUri = createPendingCameraImage();
            if (pendingCameraUri != null) {
                intent.putExtra(MediaStore.EXTRA_OUTPUT, pendingCameraUri);
                intent.setClipData(ClipData.newRawUri("Captured document", pendingCameraUri));
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            }
        }
        try {
            startActivityForResult(intent, REQUEST_CAMERA);
        } catch (ActivityNotFoundException | SecurityException exception) {
            Log.e(TAG, "Unable to open the camera", exception);
            discardPendingCameraImage(pendingCameraUri);
            pendingCameraUri = null;
            Toast.makeText(this, "Не удалось открыть камеру.", Toast.LENGTH_SHORT).show();
        }
    }

    private Uri createPendingCameraImage() {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                "zachetka_document_" + System.currentTimeMillis() + ".jpg");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/Zachetka"
        );
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        try {
            return getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        } catch (SecurityException | IllegalArgumentException exception) {
            Log.e(TAG, "Unable to create a camera output file", exception);
            return null;
        }
    }

    private void discardPendingCameraImage(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            getContentResolver().delete(uri, null, null);
        } catch (SecurityException | IllegalArgumentException exception) {
            Log.e(TAG, "Unable to remove an unused camera image", exception);
        }
    }

    private boolean publishPendingCameraImage(Uri uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return true;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.IS_PENDING, 0);
        try {
            return getContentResolver().update(uri, values, null, null) > 0;
        } catch (SecurityException | IllegalArgumentException exception) {
            Log.e(TAG, "Unable to publish the captured image", exception);
            return false;
        }
    }

    private Uri saveCameraThumbnail(Intent result) throws IOException {
        if (result == null || result.getExtras() == null) {
            return null;
        }
        Object thumbnailValue = result.getExtras().get("data");
        if (!(thumbnailValue instanceof Bitmap)) {
            return null;
        }
        File directory = new File(getFilesDir(), "captured_documents");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Unable to create the captured documents directory");
        }
        File image = new File(
                directory,
                "document_" + pendingDocumentIndex + "_" + System.currentTimeMillis() + ".jpg"
        );
        try (FileOutputStream output = new FileOutputStream(image)) {
            if (!((Bitmap) thumbnailValue).compress(Bitmap.CompressFormat.JPEG, 90, output)) {
                throw new IOException("Unable to save the captured photo");
            }
        }
        return Uri.fromFile(image);
    }

    private void handleCameraResult(int resultCode, Intent data) {
        Uri capturedImage = pendingCameraUri;
        pendingCameraUri = null;
        if (resultCode != RESULT_OK) {
            discardPendingCameraImage(capturedImage);
            return;
        }

        if (capturedImage != null && publishPendingCameraImage(capturedImage)) {
            long size = getDocumentSize(capturedImage);
            if (size > 0 && size <= MAX_DOCUMENT_SIZE) {
                attachDocument(capturedImage, false);
                return;
            }
            discardPendingCameraImage(capturedImage);
            if (size > MAX_DOCUMENT_SIZE) {
                Toast.makeText(this, "Выберите фото размером до 20 МБ.", Toast.LENGTH_SHORT).show();
                return;
            }
        } else {
            discardPendingCameraImage(capturedImage);
        }

        try {
            Uri thumbnail = saveCameraThumbnail(data);
            if (thumbnail != null) {
                attachDocument(thumbnail, false);
            } else {
                Toast.makeText(this, "Камера не вернула фото.", Toast.LENGTH_SHORT).show();
            }
        } catch (IOException | SecurityException exception) {
            Log.e(TAG, "Unable to save the captured photo", exception);
            Toast.makeText(this, "Не удалось сохранить фото.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openDocumentPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/pdf",
                "image/jpeg",
                "image/png"
        });
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_DOCUMENT);
        } catch (ActivityNotFoundException exception) {
            Log.e(TAG, "Unable to open the document picker", exception);
            Toast.makeText(this, "Не удалось открыть файл.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CAMERA) {
            handleCameraResult(resultCode, data);
            return;
        }
        if (requestCode != REQUEST_DOCUMENT || resultCode != RESULT_OK || data == null
                || data.getData() == null) {
            return;
        }
        if (pendingDocumentIndex < 0 || pendingDocumentIndex >= DOCUMENT_TITLES.length) {
            Log.e(TAG, "A document was selected without a pending document field");
            Toast.makeText(this, "Не удалось определить поле документа.", Toast.LENGTH_SHORT).show();
            return;
        }
        attachDocument(data.getData(), true);
    }

    private void attachDocument(Uri uri, boolean persistable) {
        if (pendingDocumentIndex < 0 || pendingDocumentIndex >= DOCUMENT_TITLES.length) {
            Log.e(TAG, "A document was selected without a pending document field");
            Toast.makeText(this, "Не удалось определить поле документа.", Toast.LENGTH_SHORT).show();
            return;
        }
        String mimeType = getContentResolver().getType(uri);
        if (mimeType == null && "file".equals(uri.getScheme())) {
            mimeType = "image/jpeg";
        }
        if (!"application/pdf".equals(mimeType)
                && !"image/jpeg".equals(mimeType)
                && !"image/png".equals(mimeType)) {
            Toast.makeText(this, "Выберите PDF, JPG или PNG.", Toast.LENGTH_SHORT).show();
            return;
        }
        long size = getDocumentSize(uri);
        if (size <= 0 || size > MAX_DOCUMENT_SIZE) {
            Toast.makeText(this, "Выберите файл размером до 20 МБ.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (persistable) {
                getContentResolver().takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                );
            }
            applicationState().edit()
                    .putString("document_" + pendingDocumentIndex, uri.toString())
                    .apply();
            Toast.makeText(this, "Документ прикреплён.", Toast.LENGTH_SHORT).show();
            showDocuments();
        } catch (SecurityException exception) {
            Log.e(TAG, "Unable to attach the selected document", exception);
            Toast.makeText(this, "Не удалось прикрепить документ.", Toast.LENGTH_SHORT).show();
        }
    }

    private long getDocumentSize(Uri uri) {
        try (ParcelFileDescriptor descriptor = getContentResolver().openFileDescriptor(uri, "r")) {
            if (descriptor != null) {
                long size = descriptor.getStatSize();
                if (size >= 0) {
                    return size;
                }
            }
        } catch (IOException | SecurityException exception) {
            Log.e(TAG, "Unable to read selected document size", exception);
        }
        try (android.database.Cursor cursor = getContentResolver().query(
                uri,
                new String[]{OpenableColumns.SIZE},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0);
            }
        } catch (SecurityException | IllegalArgumentException exception) {
            Log.e(TAG, "Unable to read selected document metadata", exception);
        }
        return -1;
    }

    private String getDocumentDisplayName(Uri uri) {
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            return path == null ? "фото.jpg" : new File(path).getName();
        }
        try (android.database.Cursor cursor = getContentResolver().query(
                uri,
                new String[]{OpenableColumns.DISPLAY_NAME},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (SecurityException | IllegalArgumentException exception) {
            Log.e(TAG, "Unable to read document name", exception);
        }
        return "файл";
    }

    private void showPhoneConfirmation() {
        screen = "phone";
        String phone = applicationState().getString("phone", null);
        if (phone == null
                || "+7 (900) 000-00-00".equals(phone)
                || "+7 (900) 000-00-01".equals(phone)) {
            phone = generateRandomPhone();
            applicationState().edit().putString("phone", phone).apply();
        }
        LinearLayout page = applicationPage();
        page.addView(button("‹   Назад", WHITE, BLUE, () -> saveApplicationStep("documents")));
        page.addView(space(30));
        page.addView(label("Это ваш номер?", 27, INK, true));
        page.addView(space(36));
        TextView number = label(phone, 23, INK, true);
        number.setGravity(Gravity.CENTER);
        page.addView(number, matchWrap());
        page.addView(space(30));
        page.addView(button(
                "Нет, попробовать ещё раз",
                BLUE,
                WHITE,
                () -> {
                    applicationState().edit().putString("phone", generateRandomPhone()).apply();
                    showPhoneConfirmation();
                }
        ), matchWrap());
        page.addView(space(10));
        page.addView(button(
                "Подтвердить номер",
                WHITE,
                BLUE,
                () -> saveApplicationStep("birthDate")
        ), matchWrap());
        page.addView(space(18));
        addPremiumCard(page, "Ввести номер самостоятельно", demoPriceDetail("manual_phone"),
                () -> showAccessOffer(
                        "Ввести номер самостоятельно",
                        "manual_phone",
                        () -> saveApplicationStep("manualPhone")
                ));
        setContentView(scrollPage(page));
    }

    private String generateRandomPhone() {
        StringBuilder phone = new StringBuilder("+79");
        for (int i = 0; i < 9; i++) {
            phone.append(ThreadLocalRandom.current().nextInt(10));
        }
        return phone.toString();
    }

    private void showManualPhoneEntry() {
        screen = "manualPhone";
        LinearLayout page = applicationPage();
        page.addView(button("‹   Назад", WHITE, BLUE, () -> saveApplicationStep("phone")));
        page.addView(space(24));
        page.addView(label("Ввести номер самостоятельно", 26, INK, true));
        page.addView(space(20));
        EditText phone = applicationField(
                applicationState().getString("phone", ""),
                InputType.TYPE_CLASS_PHONE
        );
        addApplicationField(page, "Номер телефона", phone);
        page.addView(button("Продолжить", BLUE, WHITE, () -> {
            String value = phone.getText().toString().trim();
            if (value.replaceAll("\\D", "").length() < 10) {
                phone.setError("Проверьте номер телефона");
            } else {
                applicationState().edit().putString("phone", value).apply();
                saveApplicationStep("birthDate");
            }
        }), matchWrap());
        setContentView(scrollPage(page));
    }

    private void showBirthDate() {
        screen = "birthDate";
        SharedPreferences state = applicationState();
        int year = state.getInt("birth_year", 1);
        int month = state.getInt("birth_month", 1);
        try {
            birthMonth = YearMonth.of(year, month);
        } catch (RuntimeException exception) {
            Log.w(TAG, "Saved birth month is invalid; using January 0001", exception);
            birthMonth = YearMonth.of(1, 1);
        }
        selectedBirthDay = Math.min(
                state.getInt("birth_day", 1),
                birthMonth.lengthOfMonth()
        );

        LinearLayout page = applicationPage();
        page.addView(button("‹   Назад", WHITE, BLUE, () -> saveApplicationStep("phone")));
        page.addView(space(24));
        page.addView(label("Дата рождения", 27, INK, true));
        page.addView(space(14));

        LinearLayout calendar = new LinearLayout(this);
        calendar.setOrientation(LinearLayout.VERTICAL);
        calendar.setPadding(dp(12), dp(12), dp(12), dp(12));
        calendar.setBackground(roundRect(Color.rgb(245, 248, 253), 0, 10));
        TextView monthTitle = label(
                birthMonth.getMonth().getDisplayName(TextStyle.FULL, new Locale("ru"))
                        + " " + String.format(Locale.ROOT, "%04d", birthMonth.getYear()),
                17,
                INK,
                true
        );
        monthTitle.setGravity(Gravity.CENTER);
        calendar.addView(monthTitle, matchWrap());
        calendar.addView(space(12));

        LinearLayout weekHeader = new LinearLayout(this);
        String[] weekdays = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
        for (String weekday : weekdays) {
            TextView dayName = label(weekday, 11, MUTED, true);
            dayName.setGravity(Gravity.CENTER);
            weekHeader.addView(dayName, new LinearLayout.LayoutParams(0, dp(36), 1));
        }
        calendar.addView(weekHeader, matchWrap());

        int firstDayOffset = birthMonth.atDay(1).getDayOfWeek().getValue() - 1;
        LinearLayout week = new LinearLayout(this);
        int cells = 0;
        for (int i = 0; i < firstDayOffset; i++) {
            week.addView(new View(this), new LinearLayout.LayoutParams(0, dp(40), 1));
            cells++;
        }
        for (int day = 1; day <= birthMonth.lengthOfMonth(); day++) {
            final int dayNumber = day;
            TextView dayCell = label(
                    Integer.toString(day),
                    14,
                    day == selectedBirthDay ? WHITE : INK,
                    day == selectedBirthDay
            );
            dayCell.setGravity(Gravity.CENTER);
            if (day == selectedBirthDay) {
                dayCell.setBackground(roundRect(BLUE, 0, 20));
            }
            dayCell.setClickable(true);
            dayCell.setFocusable(true);
            dayCell.setOnClickListener(view -> {
                selectedBirthDay = dayNumber;
                state.edit().putInt("birth_day", dayNumber).apply();
                showBirthDate();
            });
            week.addView(dayCell, new LinearLayout.LayoutParams(0, dp(40), 1));
            cells++;
            if (cells % 7 == 0) {
                calendar.addView(week, matchWrap());
                week = new LinearLayout(this);
            }
        }
        if (cells % 7 != 0) {
            while (cells % 7 != 0) {
                week.addView(new View(this), new LinearLayout.LayoutParams(0, dp(40), 1));
                cells++;
            }
            calendar.addView(week, matchWrap());
        }
        page.addView(calendar, matchWrap());
        page.addView(space(12));
        page.addView(button("На месяц вперёд", WHITE, BLUE, () -> {
            birthMonth = birthMonth.plusMonths(1);
            selectedBirthDay = 1;
            persistBirthMonth();
            showBirthDate();
        }), matchWrap());
        page.addView(space(10));
        page.addView(button("Подтвердить дату", BLUE, WHITE, () -> {
            persistBirthMonth();
            state.edit().putInt("birth_day", selectedBirthDay).apply();
            saveApplicationStep("password");
        }), matchWrap());
        page.addView(space(18));
        addPremiumCard(
                page,
                "Выбрать дату без пролистывания",
                demoPriceDetail("fast_birth_date"),
                () -> showAccessOffer(
                        "Выбрать дату без пролистывания",
                        "fast_birth_date",
                        this::showBirthDatePicker
                )
        );
        setContentView(scrollPage(page));
    }

    private void showBirthDatePicker() {
        new DatePickerDialog(
                this,
                (picker, year, month, day) -> {
                    birthMonth = YearMonth.of(year, month + 1);
                    selectedBirthDay = day;
                    persistBirthMonth();
                    applicationState().edit().putInt("birth_day", selectedBirthDay).apply();
                    saveApplicationStep("password");
                },
                birthMonth.getYear(),
                birthMonth.getMonthValue() - 1,
                selectedBirthDay
        ).show();
    }

    private void persistBirthMonth() {
        applicationState().edit()
                .putInt("birth_year", birthMonth.getYear())
                .putInt("birth_month", birthMonth.getMonthValue())
                .apply();
    }

    private void showPasswordSetup() {
        screen = "password";
        LinearLayout page = applicationPage();
        page.addView(button("‹   Назад", WHITE, BLUE, () -> saveApplicationStep("birthDate")));
        page.addView(space(24));
        page.addView(label("Согласование пароля", 27, INK, true));
        page.addView(space(6));
        page.addView(label("Проверьте требования к паролю", 14, MUTED, false));
        page.addView(space(20));
        EditText password = applicationField(
                demoPassword,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );
        password.setSelection(password.getText().length());
        password.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                demoPassword = value.toString();
            }

            @Override
            public void afterTextChanged(android.text.Editable value) {
            }
        });
        addApplicationField(page, "Пароль", password);
        page.addView(label("Требования к паролю", 14, INK, true));
        page.addView(space(8));
        page.addView(label("Не менее 5 символов", 13, MUTED, false));
        page.addView(space(22));
        page.addView(button("Согласовать", BLUE, WHITE, () -> {
            String value = password.getText().toString();
            if (value.trim().length() < 5) {
                password.setError("Введите не менее 5 символов");
            } else {
                demoPassword = value;
                applicationState().edit().putBoolean("password_set", true).apply();
                saveApplicationStep("agreement");
            }
        }), matchWrap());
        page.addView(space(18));
        addPremiumCard(
                page,
                "Создать пароль без ограничений",
                demoPriceDetail("unrestricted_password"),
                () -> showAccessOffer(
                        "Создать пароль без ограничений",
                        "unrestricted_password",
                        () -> saveApplicationStep("agreement")
                )
        );
        setContentView(scrollPage(page));
    }

    private void showAgreement() {
        screen = "agreement";
        LinearLayout page = applicationPage();
        page.addView(button("‹   Назад", WHITE, BLUE, () -> saveApplicationStep("password")));
        page.addView(space(24));
        page.addView(label("Согласование регистрации", 27, INK, true));
        page.addView(space(20));
        page.addView(label(
                "Перед продолжением ознакомьтесь с условиями заявления на доступ к заданиям.",
                14,
                MUTED,
                false
        ));
        page.addView(space(20));
        addAgreementSection(page, "1. Обработка заявления",
                "Предоставление расширенных возможностей приложения осуществляется в пределах согласованного расчётного периода.");
        addAgreementSection(page, "2. Порядок согласования",
                "Заявление направляется на проверку комплектности сведений, уточнение тарифа и подтверждение доступа.");
        addAgreementSection(page, "3. Активация",
                "Отправка заявления не означает активации доступа. Срок рассмотрения определяется порядком согласования.");
        addAgreementSection(page, "4. Расчётный период",
                "Расчётный период подлежит дополнительному согласованию после рассмотрения заявления.");
        page.addView(button("Согласовать", BLUE, WHITE, () -> {
            applicationState().edit()
                    .putBoolean("agreement_accepted", true)
                    .putString("access_status", "pending")
                    .putString("status_return", "agreement")
                    .apply();
            saveApplicationStep("status");
        }), matchWrap());
        page.addView(space(12));
        page.addView(button("Продолжить без согласования", WHITE, BLUE, () -> {
            applicationState().edit()
                    .putBoolean("agreement_accepted", false)
                    .putString("access_status", "not_agreed")
                    .putString("status_return", "agreement")
                    .apply();
            saveApplicationStep("status");
        }), matchWrap());
        page.addView(space(12));
        page.addView(label(
                "Это локальная демонстрация: заявление, платежи и проверка данных не отправляются и не выполняются.",
                12,
                MUTED,
                false
        ));
        setContentView(scrollPage(page));
    }

    private void addAgreementSection(LinearLayout page, String title, String detail) {
        page.addView(label(title, 15, INK, true));
        page.addView(space(5));
        page.addView(label(detail, 13, MUTED, false));
        page.addView(space(18));
    }

    private void showApplicationStatus() {
        screen = "status";
        boolean agreementAccepted = applicationState().getBoolean("agreement_accepted", false);
        LinearLayout page = applicationPage();
        page.addView(space(30));
        page.addView(label(
                agreementAccepted
                        ? "Заявление находится на согласовании"
                        : "Доступ не согласован",
                24,
                INK,
                true
        ));
        page.addView(space(8));
        page.addView(label(
                agreementAccepted
                        ? "День 1 из 120 · Заявление на рассмотрении"
                        : "День 1 из 120 · Доступ не согласован",
                14,
                MUTED,
                false
        ));
        page.addView(space(28));
        page.addView(label("Регистрация", 18, INK, true));
        page.addView(space(8));
        String[] registrationStages = {
                "Проверка анкеты",
                "Идентификация пользователя",
                "Проверка документов",
                "Согласование кафедрой",
                "Рассмотрение учебной частью",
                "Подтверждение доступа",
                "Активация учётной записи"
        };
        for (int i = 0; i < registrationStages.length; i++) {
            boolean current = agreementAccepted && i == 0;
            addStatusRow(
                    page,
                    current ? "●" : "○",
                    registrationStages[i],
                    current ? "В процессе" : agreementAccepted ? "Ожидает" : "Доступ не согласован",
                    current ? BLUE : MUTED
            );
        }
        page.addView(space(18));
        page.addView(label("Согласование доступа", 18, INK, true));
        page.addView(space(8));
        String[] accessStages = {
                "Проверка заявления",
                "Уточнение тарифа",
                "Проверка комплектности сведений",
                "Согласование расчётного периода",
                "Подтверждение оплаты",
                "Активация доступа"
        };
        for (String stage : accessStages) {
            addStatusRow(
                    page,
                    "○",
                    stage,
                    agreementAccepted ? "Ожидает" : "Доступ не согласован",
                    MUTED
            );
        }
        page.addView(space(24));
        page.addView(label(
                "Реальная отправка, идентификация, проверка документов, оплата и активация не выполняются.",
                12,
                MUTED,
                false
        ));
        page.addView(space(24));
        page.addView(button("Открыть все дисциплины", BLUE, WHITE, () -> {
            applicationState().edit().putString("step", "main").apply();
            openHome();
        }), matchWrap());
        page.addView(space(16));
        addPremiumCard(
                page,
                "Ускорить рассмотрение заявления",
                demoPriceDetail("accelerated_review"),
                () -> showAccessOffer(
                        "Ускорить рассмотрение заявления",
                        "accelerated_review",
                        () -> Toast.makeText(
                                this,
                                "Ускорение рассмотрения недоступно в демонстрационной версии.",
                                Toast.LENGTH_SHORT
                        ).show()
                )
        );
        setContentView(scrollPage(page));
    }

    private void openHome() {
        try {
            showHome();
        } catch (IOException exception) {
            Log.e(TAG, "Unable to open the subjects screen", exception);
            showDatabaseError(exception);
        }
    }

    private void addStatusRow(LinearLayout page, String icon, String title, String status, int color) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        TextView marker = label(icon, 19, color, true);
        marker.setGravity(Gravity.CENTER);
        row.addView(marker, new LinearLayout.LayoutParams(dp(40), dp(42)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(label(title, 15, INK, true));
        text.addView(space(4));
        text.addView(label(status, 12, color, false));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(row, matchWrap());
        View divider = new View(this);
        divider.setBackgroundColor(Color.rgb(217, 226, 239));
        page.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
        ));
    }

    private void showHome() throws IOException {
        screen = "home";
        selectedSubject = null;

        LinearLayout page = page();
        page.addView(label("УЧЕБНЫЙ ПЛАН", 12, BLUE, true));
        page.addView(label("Зачётка", 32, INK, true));
        page.addView(label("Подготовка к сессии", 16, MUTED, false));
        page.addView(space(20));

        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.HORIZONTAL);
        int total = database.getTotalQuestionCount();
        int answered = database.getAnsweredQuestionCount(null);
        summary.addView(statCard(String.valueOf(total), "вопросов в базе"), weighted());
        summary.addView(spaceWidth(10));
        summary.addView(statCard(String.valueOf(answered), "уже пройдено"), weighted());
        page.addView(summary);
        page.addView(space(22));

        QuestionDatabase.QuizSession activeSession = database.getActiveQuizSession();
        if (activeSession != null) {
            QuestionDatabase.Subject activeSubject = database.getSubject(activeSession.subjectId);
            if (activeSubject != null) {
                page.addView(button(
                        "Продолжить начатый тест · " + activeSubject.title,
                        BLUE,
                        WHITE,
                        () -> resumeQuiz(activeSession)
                ), matchWrap());
                page.addView(space(14));
            }
        }

        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setHint("Найти дисциплину");
        search.setPadding(dp(16), dp(12), dp(16), dp(12));
        search.setBackground(roundRect(WHITE, 0, 14));
        search.setText(searchQuery);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                searchQuery = value.toString();
                try {
                    refreshSubjects();
                } catch (IOException exception) {
                    showDatabaseError(exception);
                }
            }

            @Override
            public void afterTextChanged(android.text.Editable value) {
            }
        });
        page.addView(search, matchWrap());
        page.addView(space(18));
        page.addView(label("Семестр", 20, INK, true));
        page.addView(space(10));

        HorizontalScrollView semesterScroll = new HorizontalScrollView(this);
        semesterScroll.setHorizontalScrollBarEnabled(false);
        semesterScroll.setFillViewport(false);
        LinearLayout semesters = new LinearLayout(this);
        semesters.setOrientation(LinearLayout.HORIZONTAL);
        TextView selectedSemesterChip = null;
        for (int semester = 0; semester <= 9; semester++) {
            final int semesterId = semester;
            TextView chip = button(
                    semester == 0 ? "Все" : String.valueOf(semester),
                    semester == selectedSemester ? BLUE : WHITE,
                    semester == selectedSemester ? WHITE : INK
            );
            chip.setMinWidth(dp(46));
            chip.setContentDescription(semester == 0 ? "Все семестры" : "Семестр " + semester);
            if (semester == selectedSemester) {
                selectedSemesterChip = chip;
            }
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(44)
            );
            chipParams.rightMargin = dp(8);
            semesters.addView(chip, chipParams);
            chip.setOnClickListener(view -> {
                selectedSemester = semesterId;
                try {
                    showHome();
                } catch (IOException exception) {
                    showDatabaseError(exception);
                }
            });
        }
        semesterScroll.addView(semesters, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        if (selectedSemesterChip != null && selectedSemester != 0) {
            TextView chipToReveal = selectedSemesterChip;
            semesterScroll.post(() -> semesterScroll.smoothScrollTo(
                    Math.max(0, chipToReveal.getLeft() - dp(16)),
                    0
            ));
        }
        page.addView(semesterScroll, matchWrap());
        page.addView(space(18));

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.addView(label("Дисциплины", 20, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(label(
                selectedSemester == 0 ? "Все семестры" : selectedSemester + " семестр",
                13,
                MUTED,
                false
        ));
        page.addView(heading);
        page.addView(space(8));

        subjectList = new LinearLayout(this);
        subjectList.setOrientation(LinearLayout.VERTICAL);
        page.addView(subjectList, matchWrap());
        page.addView(space(12));
        page.addView(label(
                "Вопросы учебные и требуют сверки с материалами преподавателя.",
                12,
                MUTED,
                false
        ));

        setTabContent(page, "subjects");
        refreshSubjects();
    }

    private void refreshSubjects() throws IOException {
        if (subjectList == null || !"home".equals(screen)) {
            return;
        }
        subjectList.removeAllViews();
        List<QuestionDatabase.Subject> subjects =
                database.getSubjects(selectedSemester, searchQuery);
        if (subjects.isEmpty()) {
            subjectList.addView(label("Ничего не найдено в этом семестре.", 14, MUTED, false));
            return;
        }
        for (QuestionDatabase.Subject subject : subjects) {
            subjectList.addView(subjectCard(subject), matchWrap());
            subjectList.addView(space(10));
        }
    }

    private View subjectCard(QuestionDatabase.Subject subject) {
        LinearLayout card = card();
        card.setPadding(dp(16), dp(15), dp(16), dp(15));
        card.addView(label(subject.title, 16, INK, true));
        if (selectedSemester == 0) {
            card.addView(space(4));
            card.addView(label("Семестр " + subject.semesterId, 12, MUTED, false));
        }
        if (!subject.assessments.isEmpty()) {
            card.addView(space(5));
            card.addView(label(subject.assessments, 13, MUTED, false));
        }
        card.addView(space(9));
        LinearLayout details = new LinearLayout(this);
        details.setGravity(Gravity.CENTER_VERTICAL);
        TextView code = label(subject.code, 12, BLUE, true);
        details.addView(code, new LinearLayout.LayoutParams(0, -2, 1));
        details.addView(label(subject.questionCount + " вопросов  ›", 13, MUTED, false));
        card.addView(details);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(view -> showSubject(subject));
        return card;
    }

    private void showSubject(QuestionDatabase.Subject subject) {
        screen = "subject";
        selectedSubject = subject;
        try {
            int answered = database.getAnsweredQuestionCount(subject.id);
            LinearLayout page = page();
            page.addView(button("‹   К списку дисциплин", WHITE, BLUE, () -> {
                try {
                    showHome();
                } catch (IOException exception) {
                    showDatabaseError(exception);
                }
            }));
            page.addView(space(22));
            page.addView(label("СЕМЕСТР " + subject.semesterId, 12, BLUE, true));
            page.addView(space(5));
            page.addView(label(subject.title, 27, INK, true));
            page.addView(space(12));
            if (!subject.assessments.isEmpty()) {
                page.addView(label("Форма контроля: " + subject.assessments, 14, MUTED, false));
            }
            page.addView(space(18));

            LinearLayout info = card();
            info.setPadding(dp(18), dp(17), dp(18), dp(17));
            info.addView(label(String.valueOf(subject.questionCount), 30, BLUE, true));
            info.addView(label("тренировочных вопросов", 14, MUTED, false));
            info.addView(space(12));
            ProgressBar progress = new ProgressBar(
                    this,
                    null,
                    android.R.attr.progressBarStyleHorizontal
            );
            progress.setMax(Math.max(1, subject.questionCount));
            progress.setProgress(Math.min(answered, subject.questionCount));
            progress.setProgressTintList(ColorStateList.valueOf(BLUE));
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(CANVAS));
            info.addView(progress, matchWrap());
            info.addView(space(5));
            info.addView(label(
                    answered + " из " + subject.questionCount + " пройдено",
                    12,
                    MUTED,
                    false
            ));
            page.addView(info);
            page.addView(space(24));
            page.addView(button("Начать тест", BLUE, WHITE, () -> showTestSetup(subject)), matchWrap());
            page.addView(space(10));
            page.addView(button(
                    "Редактор вопросов",
                    WHITE,
                    BLUE,
                    () -> showQuestionEditor(subject)
            ), matchWrap());
            page.addView(space(14));
            page.addView(label(
                    "Вопросы являются тренировочными и не заменяют официальные материалы курса.",
                    13,
                    MUTED,
                    false
            ));
            List<QuestionDatabase.QuizResult> results = database.getRecentQuizResults(subject.id);
            if (!results.isEmpty()) {
                page.addView(space(12));
                page.addView(button(
                        "История результатов · " + results.size(),
                        WHITE,
                        BLUE,
                        () -> showQuizHistory(subject)
                ), matchWrap());
            }
            setContentView(scrollPage(page));
        } catch (IOException exception) {
            showDatabaseError(exception);
        }
    }

    private void showQuizHistory(QuestionDatabase.Subject subject) {
        screen = "quizHistory";
        try {
            LinearLayout page = page();
            page.addView(button("‹   К дисциплине", WHITE, BLUE, () -> showSubject(subject)));
            page.addView(space(20));
            page.addView(label("История результатов", 26, INK, true));
            page.addView(space(6));
            page.addView(label(subject.title, 14, MUTED, false));
            page.addView(space(14));
            List<QuestionDatabase.QuizResult> results = database.getRecentQuizResults(subject.id);
            if (results.isEmpty()) {
                page.addView(label("Завершённых тестов пока нет.", 14, MUTED, false));
            }
            DateFormat dateFormat = DateFormat.getDateTimeInstance(
                    DateFormat.SHORT,
                    DateFormat.SHORT
            );
            for (QuestionDatabase.QuizResult result : results) {
                String mode = "exam".equals(result.mode) ? "Экзамен" : "Подготовка";
                page.addView(button(
                        mode + " · " + result.correctAnswers + " / " + result.totalQuestions
                                + " · " + dateFormat.format(new Date(result.finishedAt)),
                        WHITE,
                        INK,
                        () -> showSavedResult(result.id)
                ), matchWrap());
                page.addView(space(8));
            }
            setContentView(scrollPage(page));
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to load saved quiz results", exception);
            showDatabaseError(exception);
        }
    }

    private void showSavedResult(long sessionId) {
        try {
            QuestionDatabase.QuizSession saved = database.getCompletedQuizSession(sessionId);
            if (saved == null || saved.questions.isEmpty()) {
                throw new IllegalStateException("The saved test result is unavailable");
            }
            selectedSubject = database.getSubject(saved.subjectId);
            if (selectedSubject == null) {
                throw new IllegalStateException("The saved test subject is unavailable");
            }
            Map<String, QuestionDatabase.Question> questionById = new HashMap<>();
            for (QuestionDatabase.Question question : database.getQuestions(saved.subjectId)) {
                questionById.put(question.id, question);
            }
            questions = new ArrayList<>();
            selectedAnswers = new ArrayList<>();
            wrongQuestions = new ArrayList<>();
            for (QuestionDatabase.SessionQuestion item : saved.questions) {
                QuestionDatabase.Question question = questionById.get(item.questionId);
                if (question == null) {
                    throw new IllegalStateException("A saved question is no longer available");
                }
                questions.add(question);
                int answerIndex = -1;
                for (int i = 0; i < question.answers.size(); i++) {
                    if (question.answers.get(i).id.equals(item.selectedAnswerId)) {
                        answerIndex = i;
                        break;
                    }
                }
                selectedAnswers.add(answerIndex);
                if (answerIndex < 0 || !question.answers.get(answerIndex).correct) {
                    wrongQuestions.add(question);
                }
            }
            correctAnswers = saved.correctAnswers;
            quizMode = saved.mode;
            quizSessionId = saved.id;
            renderResult();
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to reopen a saved quiz result", exception);
            showDatabaseError(exception);
        }
    }

    private void showTestSetup(QuestionDatabase.Subject subject) {
        selectedSubject = subject;
        screen = "testSetup";
        try {
            List<QuestionDatabase.Question> allQuestions = database.getQuestions(subject.id);
            List<String> incorrectIds = database.getIncorrectQuestionIds(subject.id);
            LinearLayout page = page();
            page.addView(button("‹   К дисциплине", WHITE, BLUE, () -> showSubject(subject)));
            page.addView(space(22));
            page.addView(label("Настройка теста", 27, INK, true));
            page.addView(space(7));
            page.addView(label(subject.title, 15, MUTED, false));
            page.addView(space(20));

            page.addView(label("Режим", 18, INK, true));
            page.addView(space(8));
            page.addView(button(
                    quizMode.equals("exam") ? "✓  Экзамен" : "Экзамен",
                    quizMode.equals("exam") ? BLUE : WHITE,
                    quizMode.equals("exam") ? WHITE : INK,
                    () -> {
                        quizMode = "exam";
                        showTestSetup(subject);
                    }
            ), matchWrap());
            page.addView(space(8));
            page.addView(button(
                    quizMode.equals("practice") ? "✓  Подготовка" : "Подготовка",
                    quizMode.equals("practice") ? BLUE : WHITE,
                    quizMode.equals("practice") ? WHITE : INK,
                    () -> {
                        quizMode = "practice";
                        showTestSetup(subject);
                    }
            ), matchWrap());
            page.addView(space(18));

            page.addView(label("Вопросы", 18, INK, true));
            page.addView(space(8));
            page.addView(button(
                    quizFilter.equals("all") ? "✓  Пройти все вопросы" : "Пройти все вопросы",
                    quizFilter.equals("all") ? BLUE : WHITE,
                    quizFilter.equals("all") ? WHITE : INK,
                    () -> {
                        quizFilter = "all";
                        showTestSetup(subject);
                    }
            ), matchWrap());
            page.addView(space(8));
            page.addView(button(
                    quizFilter.equals("errors")
                            ? "✓  Работа над ошибками (" + incorrectIds.size() + ")"
                            : "Работа над ошибками · " + incorrectIds.size(),
                    quizFilter.equals("errors") ? BLUE : WHITE,
                    quizFilter.equals("errors") ? WHITE : INK,
                    () -> {
                        quizFilter = "errors";
                        showTestSetup(subject);
                    }
            ), matchWrap());
            page.addView(space(14));
            page.addView(label(
                    quizFilter.equals("errors")
                            ? "В тест попадут вопросы, на которые раньше отвечали неверно."
                            : "Все вопросы дисциплины. Ответы и пояснения можно посмотреть после завершения.",
                    13,
                    MUTED,
                    false
            ));
            page.addView(space(20));
            int questionCount = quizFilter.equals("errors") ? incorrectIds.size() : allQuestions.size();
            page.addView(button(
                    "Начать тест · " + questionCount + " вопросов",
                    BLUE,
                    WHITE,
                    this::startQuiz
            ), matchWrap());
            if (questionCount == 0) {
                page.addView(space(8));
                page.addView(label(
                        "Для выбранного режима пока нет вопросов.",
                        13,
                        MUTED,
                        false
                ));
            }
            setContentView(scrollPage(page));
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to prepare the quiz", exception);
            showDatabaseError(exception);
        }
    }

    private void startQuiz() {
        if (selectedSubject == null) {
            return;
        }
        try {
            startQuiz(null, quizMode, quizFilter);
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to start the quiz", exception);
            showDatabaseError(exception);
        }
    }

    private void startQuiz(List<QuestionDatabase.Question> selectedQuestions, String mode, String filter)
            throws IOException {
        if (selectedSubject == null) {
            return;
        }
        questions = selectedQuestions == null
                ? database.getQuestions(selectedSubject.id)
                : new ArrayList<>(selectedQuestions);
        if (selectedQuestions == null && "errors".equals(filter)) {
            Set<String> incorrectIds = new HashSet<>(database.getIncorrectQuestionIds(selectedSubject.id));
            questions.removeIf(question -> !incorrectIds.contains(question.id));
        }
        if (questions.isEmpty()) {
            Toast.makeText(this, "В выбранном режиме пока нет вопросов.", Toast.LENGTH_SHORT).show();
            return;
        }
        quizMode = mode;
        quizFilter = filter;
        quizSessionId = database.startQuizSession(selectedSubject.id, mode, questions);
        selectedAnswers = new ArrayList<>(Collections.nCopies(questions.size(), -1));
        questionIndex = 0;
        correctAnswers = 0;
        selectedAnswerIndex = -1;
        renderQuestion();
    }

    private void resumeQuiz(QuestionDatabase.QuizSession session) {
        try {
            selectedSubject = database.getSubject(session.subjectId);
            if (selectedSubject == null || session.questions.isEmpty()) {
                throw new IllegalStateException("The saved test is incomplete");
            }
            Map<String, QuestionDatabase.Question> questionById = new HashMap<>();
            for (QuestionDatabase.Question question : database.getQuestions(session.subjectId)) {
                questionById.put(question.id, question);
            }
            questions = new ArrayList<>();
            selectedAnswers = new ArrayList<>();
            correctAnswers = 0;
            for (QuestionDatabase.SessionQuestion item : session.questions) {
                QuestionDatabase.Question question = questionById.get(item.questionId);
                if (question == null) {
                    throw new IllegalStateException("A saved test question is no longer available");
                }
                questions.add(question);
                int answerIndex = -1;
                for (int i = 0; i < question.answers.size(); i++) {
                    if (question.answers.get(i).id.equals(item.selectedAnswerId)) {
                        answerIndex = i;
                        break;
                    }
                }
                selectedAnswers.add(answerIndex);
                if (answerIndex >= 0 && question.answers.get(answerIndex).correct) {
                    correctAnswers++;
                }
            }
            quizSessionId = session.id;
            quizMode = session.mode;
            questionIndex = Math.max(0, Math.min(session.currentPosition, questions.size() - 1));
            selectedAnswerIndex = selectedAnswers.get(questionIndex);
            renderQuestion();
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to resume the saved quiz", exception);
            showDatabaseError(exception);
        }
    }

    private void renderQuestion() {
        screen = "quiz";
        QuestionDatabase.Question question = questions.get(questionIndex);
        selectedAnswerIndex = selectedAnswers.get(questionIndex);
        LinearLayout page = page();
        page.addView(button("‹   Выйти из теста", WHITE, BLUE, () -> showSubject(selectedSubject)));
        page.addView(space(20));

        LinearLayout progressRow = new LinearLayout(this);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        progressRow.addView(label(
                "ВОПРОС " + (questionIndex + 1) + " ИЗ " + questions.size(),
                12,
                BLUE,
                true
        ), new LinearLayout.LayoutParams(0, -2, 1));
        progressRow.addView(label(correctAnswers + " верно", 12, MUTED, false));
        page.addView(progressRow);
        page.addView(space(10));

        ProgressBar progress = new ProgressBar(
                this,
                null,
                android.R.attr.progressBarStyleHorizontal
        );
        progress.setMax(questions.size());
        int answered = 0;
        for (int answerIndex : selectedAnswers) {
            if (answerIndex >= 0) {
                answered++;
            }
        }
        progress.setProgress(answered);
        progress.setProgressTintList(ColorStateList.valueOf(BLUE));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(Color.rgb(217, 226, 239)));
        page.addView(progress, matchWrap());
        page.addView(space(22));

        LinearLayout prompt = card();
        prompt.setPadding(dp(18), dp(20), dp(18), dp(20));
        prompt.addView(label(question.text, 20, INK, true));
        page.addView(prompt);
        page.addView(space(16));
        page.addView(label("Выберите ответ", 15, MUTED, true));
        page.addView(space(10));

        boolean showPracticeFeedback = "practice".equals(quizMode)
                && selectedAnswerIndex >= 0;
        for (int i = 0; i < question.answers.size(); i++) {
            final int answerIndex = i;
            QuestionDatabase.Answer answer = question.answers.get(i);
            int background = WHITE;
            int foreground = INK;
            if (showPracticeFeedback && answer.correct) {
                background = GREEN;
                foreground = WHITE;
            } else if (showPracticeFeedback && selectedAnswerIndex == i) {
                background = RED;
                foreground = WHITE;
            } else if (selectedAnswerIndex == i) {
                background = BLUE;
                foreground = WHITE;
            }

            TextView answerView = button(answer.text, background, foreground);
            answerView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            answerView.setPadding(dp(16), dp(15), dp(16), dp(15));
            page.addView(answerView, matchWrap());
            page.addView(space(8));
            if (selectedAnswerIndex < 0) {
                answerView.setOnClickListener(view -> chooseAnswer(answerIndex));
            }
        }

        if ("practice".equals(quizMode) && selectedAnswerIndex >= 0) {
            boolean correct = question.answers.get(selectedAnswerIndex).correct;
            page.addView(space(4));
            page.addView(label(
                    correct ? "Правильно" : "Неправильно",
                    17,
                    correct ? GREEN : RED,
                    true
            ));
            page.addView(space(6));
            for (QuestionDatabase.Answer answer : question.answers) {
                if (answer.correct) {
                    LinearLayout answerCard = card();
                    answerCard.setPadding(dp(14), dp(12), dp(14), dp(12));
                    answerCard.addView(label("Правильный ответ", 13, MUTED, true));
                    answerCard.addView(space(5));
                    answerCard.addView(multilineLabel(answer.text, 15, INK, false), matchWrap());
                    page.addView(answerCard, matchWrap());
                    break;
                }
            }
        }

        page.addView(space(16));

        LinearLayout navigation = new LinearLayout(this);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        if (questionIndex > 0) {
            navigation.addView(button("Предыдущий вопрос", WHITE, BLUE, () -> moveQuestion(-1)),
                    new LinearLayout.LayoutParams(0, -2, 1));
            navigation.addView(spaceWidth(8));
        }
        String nextLabel = questionIndex + 1 == questions.size()
                ? "Получить результат"
                : "Следующий вопрос";
        navigation.addView(button(nextLabel, BLUE, WHITE, () -> moveQuestion(1)),
                new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(navigation, matchWrap());
        setContentView(scrollPage(page));
    }

    private void chooseAnswer(int answerIndex) {
        if (selectedAnswers.get(questionIndex) >= 0) {
            return;
        }
        QuestionDatabase.Question question = questions.get(questionIndex);
        QuestionDatabase.Answer answer = question.answers.get(answerIndex);
        try {
            database.recordAttempt(quizSessionId, questionIndex, question, answer);
            selectedAnswers.set(questionIndex, answerIndex);
            selectedAnswerIndex = answerIndex;
            if (answer.correct) {
                correctAnswers++;
            }
            renderQuestion();
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to save quiz progress", exception);
            showDatabaseError(exception);
        }
    }

    private void moveQuestion(int direction) {
        if (direction > 0 && questionIndex == questions.size() - 1) {
            for (int answerIndex : selectedAnswers) {
                if (answerIndex < 0) {
                    Toast.makeText(this, "Ответьте на все вопросы перед завершением.", Toast.LENGTH_SHORT)
                            .show();
                    return;
                }
            }
            finishQuiz();
            return;
        }
        questionIndex = Math.max(0, Math.min(questionIndex + direction, questions.size() - 1));
        try {
            database.setQuizPosition(quizSessionId, questionIndex);
            selectedAnswerIndex = selectedAnswers.get(questionIndex);
            renderQuestion();
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to save quiz position", exception);
            showDatabaseError(exception);
        }
    }

    private void finishQuiz() {
        wrongQuestions = new ArrayList<>();
        correctAnswers = 0;
        for (int i = 0; i < questions.size(); i++) {
            int answerIndex = selectedAnswers.get(i);
            if (answerIndex >= 0 && questions.get(i).answers.get(answerIndex).correct) {
                correctAnswers++;
            } else {
                wrongQuestions.add(questions.get(i));
            }
        }
        try {
            database.completeQuizSession(quizSessionId, correctAnswers);
            renderResult();
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to save quiz result", exception);
            showDatabaseError(exception);
        }
    }

    private void renderResult() {
        screen = "result";
        LinearLayout page = page();
        page.addView(button("‹   К дисциплине", WHITE, BLUE, () -> showSubject(selectedSubject)));
        page.addView(space(34));
        page.addView(label("ТЕСТ ЗАВЕРШЁН", 12, BLUE, true));
        page.addView(space(8));
        page.addView(label("Результат", 30, INK, true));
        page.addView(space(18));

        LinearLayout result = card();
        result.setGravity(Gravity.CENTER);
        result.setPadding(dp(22), dp(26), dp(22), dp(26));
        result.addView(label(correctAnswers + " / " + questions.size(), 36, BLUE, true));
        result.addView(space(6));
        result.addView(label("правильных ответов", 15, MUTED, false));
        page.addView(result, matchWrap());
        page.addView(space(22));
        page.addView(button("Разбор всех ответов", BLUE, WHITE, () -> renderReview(false)), matchWrap());
        if (!wrongQuestions.isEmpty()) {
            page.addView(space(10));
            page.addView(button(
                    "Повторить вопросы с ошибками · " + wrongQuestions.size(),
                    WHITE,
                    BLUE,
                    this::retryWrongQuestions
            ), matchWrap());
            page.addView(space(10));
            page.addView(button(
                    "Разобрать ошибки",
                    WHITE,
                    BLUE,
                    () -> renderReview(true)
            ), matchWrap());
        }
        page.addView(space(10));
        page.addView(button("Пройти ещё раз", WHITE, BLUE, () -> showTestSetup(selectedSubject)), matchWrap());
        page.addView(space(10));
        page.addView(button("Вернуться к дисциплинам", WHITE, BLUE, () -> {
            try {
                showHome();
            } catch (IOException exception) {
                showDatabaseError(exception);
            }
        }), matchWrap());
        setContentView(scrollPage(page));
    }

    private void retryWrongQuestions() {
        if (wrongQuestions.isEmpty()) {
            return;
        }
        try {
            startQuiz(wrongQuestions, "practice", "errors");
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to start the error review", exception);
            showDatabaseError(exception);
        }
    }

    private void renderReview(boolean onlyWrong) {
        screen = "review";
        LinearLayout page = page();
        page.addView(button("‹   К результату", WHITE, BLUE, this::renderResult));
        page.addView(space(22));
        page.addView(label(onlyWrong ? "Разбор ошибок" : "Разбор всех ответов", 27, INK, true));
        page.addView(space(14));
        for (int i = 0; i < questions.size(); i++) {
            QuestionDatabase.Question question = questions.get(i);
            int answerIndex = selectedAnswers.get(i);
            boolean correct = answerIndex >= 0 && question.answers.get(answerIndex).correct;
            if (onlyWrong && correct) {
                continue;
            }
            LinearLayout questionCard = card();
            questionCard.setPadding(dp(15), dp(14), dp(15), dp(14));
            questionCard.addView(label((i + 1) + ". " + question.text, 16, INK, true));
            questionCard.addView(space(8));
            if (answerIndex >= 0) {
                questionCard.addView(label(
                        "Ваш ответ: " + question.answers.get(answerIndex).text,
                        14,
                        correct ? GREEN : RED,
                        false
                ));
            }
            for (QuestionDatabase.Answer answer : question.answers) {
                if (answer.correct) {
                    questionCard.addView(space(5));
                    questionCard.addView(multilineLabel(
                            "Правильный ответ: " + answer.text,
                            14,
                            GREEN,
                            true
                    ), matchWrap());
                    break;
                }
            }
            if (showExplanations && !question.explanation.isEmpty()) {
                questionCard.addView(space(7));
                questionCard.addView(label(question.explanation, 13, MUTED, false));
            }
            page.addView(questionCard, matchWrap());
            page.addView(space(8));
        }
        setContentView(scrollPage(page));
    }

    private void showDatabaseError() {
        showDatabaseError(new IOException("Question database could not be opened"));
    }

    private void showDatabaseError(Exception exception) {
        screen = "error";
        LinearLayout page = page();
        page.addView(label("Не удалось открыть базу вопросов", 22, INK, true));
        page.addView(space(8));
        page.addView(label(
                "Проверьте, что файл базы данных включён в приложение, и запустите его ещё раз.",
                15,
                MUTED,
                false
        ));
        setContentView(scrollPage(page));
        Toast.makeText(this, "Ошибка базы данных: " + exception.getMessage(), Toast.LENGTH_LONG).show();
    }

    private LinearLayout page() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(18), dp(20), dp(22));
        layout.setBackgroundColor(CANVAS);
        return layout;
    }

    private ScrollView scrollPage(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return scroll;
    }

    private void setTabContent(LinearLayout page, String activeTab) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CANVAS);
        root.addView(scrollPage(page), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1
        ));

        LinearLayout navigation = new LinearLayout(this);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        navigation.setPadding(dp(8), dp(6), dp(8), dp(6));
        navigation.setBackgroundColor(WHITE);
        addTab(navigation, "Предметы", "subjects".equals(activeTab), () -> {
            try {
                showHome();
            } catch (IOException exception) {
                showDatabaseError(exception);
            }
        });
        addTab(navigation, "Ведомость", "grades".equals(activeTab), this::showGradebook);
        addTab(navigation, "Профиль", "profile".equals(activeTab), this::showProfile);
        root.addView(navigation, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(58)
        ));
        setContentView(root);
    }

    private void addTab(LinearLayout navigation, String title, boolean selected, Runnable action) {
        TextView tab = button(title, selected ? BLUE : WHITE, selected ? WHITE : INK, action);
        tab.setTextSize(12);
        tab.setSingleLine(true);
        tab.setPadding(dp(2), dp(10), dp(2), dp(10));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        params.leftMargin = dp(3);
        params.rightMargin = dp(3);
        navigation.addView(tab, params);
    }

    private void showGradebook() {
        screen = "gradebook";
        try {
            List<QuestionDatabase.Subject> subjects = database.getSubjects(0, "");
            LinearLayout page = page();
            page.addView(label("Ведомость", 30, INK, true));
            page.addView(space(6));
            page.addView(label("Статистика по дисциплинам и пройденным тестам", 14, MUTED, false));
            page.addView(space(18));

            LinearLayout summary = new LinearLayout(this);
            summary.setOrientation(LinearLayout.HORIZONTAL);
            summary.addView(statCard(
                    String.valueOf(database.getTotalQuestionCount()),
                    "вопросов в базе"
            ), weighted());
            summary.addView(spaceWidth(8));
            summary.addView(statCard(
                    String.valueOf(database.getAnsweredQuestionCount(null)),
                    "вопросов пройдено"
            ), weighted());
            page.addView(summary);
            page.addView(space(20));

            int currentSemester = -1;
            for (QuestionDatabase.Subject subject : subjects) {
                if (subject.semesterId != currentSemester) {
                    currentSemester = subject.semesterId;
                    page.addView(label("Семестр " + currentSemester, 19, INK, true));
                    page.addView(space(8));
                }
                QuestionDatabase.SubjectStats stats = database.getSubjectStats(subject.id);
                LinearLayout item = card();
                item.setPadding(dp(15), dp(14), dp(15), dp(14));
                item.addView(label(subject.title, 15, INK, true));
                item.addView(space(6));
                item.addView(label(
                        stats.correctlyAnsweredQuestions + " из " + subject.questionCount
                                + " вопросов отвечены верно",
                        13,
                        MUTED,
                        false
                ));
                ProgressBar progress = new ProgressBar(
                        this,
                        null,
                        android.R.attr.progressBarStyleHorizontal
                );
                progress.setMax(Math.max(1, subject.questionCount));
                progress.setProgress(Math.min(stats.correctlyAnsweredQuestions, subject.questionCount));
                progress.setProgressTintList(ColorStateList.valueOf(BLUE));
                progress.setProgressBackgroundTintList(ColorStateList.valueOf(CANVAS));
                LinearLayout.LayoutParams progressParams = matchWrap();
                progressParams.topMargin = dp(8);
                progressParams.bottomMargin = dp(7);
                item.addView(progress, progressParams);
                String latest = stats.completedTests == 0
                        ? "Завершённых тестов пока нет"
                        : "Тестов: " + stats.completedTests + " · Последний результат: "
                                + stats.lastTestCorrect + " / " + stats.lastTestTotal;
                item.addView(label(latest, 12, MUTED, false));
                item.setClickable(true);
                item.setFocusable(true);
                item.setOnClickListener(view -> showSubject(subject));
                page.addView(item, matchWrap());
                page.addView(space(8));
            }
            setTabContent(page, "grades");
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to load the gradebook", exception);
            showDatabaseError(exception);
        }
    }

    private void showProfile() {
        screen = "profile";
        SharedPreferences preferences = getSharedPreferences("student_profile", MODE_PRIVATE);
        LinearLayout page = page();
        page.addView(label("Профиль", 30, INK, true));
        page.addView(space(6));
        page.addView(label("Настройки приложения и учебного профиля", 14, MUTED, false));
        page.addView(space(20));

        EditText studentName = new EditText(this);
        studentName.setSingleLine(true);
        studentName.setTextSize(16);
        studentName.setTextColor(INK);
        studentName.setHint("Имя студента");
        studentName.setPadding(dp(15), dp(12), dp(15), dp(12));
        studentName.setBackground(roundRect(WHITE, Color.rgb(217, 226, 239), 12));
        studentName.setText(preferences.getString("student_name", "Студент"));
        page.addView(label("Имя", 15, INK, true));
        page.addView(space(7));
        page.addView(studentName, matchWrap());
        page.addView(space(10));
        page.addView(button("Сохранить имя", BLUE, WHITE, () -> {
            String name = studentName.getText().toString().trim();
            if (name.isEmpty()) {
                studentName.setError("Введите имя");
                return;
            }
            preferences.edit().putString("student_name", name).apply();
            Toast.makeText(this, "Профиль сохранён.", Toast.LENGTH_SHORT).show();
        }), matchWrap());
        page.addView(space(18));

        CheckBox explanations = new CheckBox(this);
        explanations.setText("Показывать объяснения к ответам");
        explanations.setTextColor(INK);
        showExplanations = preferences.getBoolean("show_explanations", true);
        explanations.setChecked(showExplanations);
        explanations.setOnCheckedChangeListener((buttonView, checked) -> {
            showExplanations = checked;
            preferences.edit().putBoolean("show_explanations", checked).apply();
        });
        page.addView(explanations, matchWrap());
        page.addView(space(12));
        page.addView(button("Заявление на согласование", WHITE, BLUE, () -> {
            applicationState().edit().putString("status_return", "profile").apply();
            saveApplicationStep("status");
        }), matchWrap());
        page.addView(space(10));
        page.addView(button("Прямой доступ", WHITE, BLUE, () -> {
            applicationState().edit().putString("access_return", "profile").apply();
            saveApplicationStep("directAccess");
        }), matchWrap());
        page.addView(space(10));
        page.addView(button(
                "Редактор вопросов",
                WHITE,
                BLUE,
                this::showQuestionEditorPicker
        ), matchWrap());
        setTabContent(page, "profile");
    }

    private void showQuestionEditorPicker() {
        try {
            LinearLayout page = page();
            page.addView(button("‹   В профиль", WHITE, BLUE, this::showProfile));
            page.addView(space(20));
            page.addView(label("Выберите дисциплину", 25, INK, true));
            page.addView(space(12));
            for (QuestionDatabase.Subject subject : database.getSubjects(0, "")) {
                page.addView(button(
                        "Семестр " + subject.semesterId + " · " + subject.title,
                        WHITE,
                        INK,
                        () -> showQuestionEditor(subject)
                ), matchWrap());
                page.addView(space(7));
            }
            screen = "questionEditorPicker";
            setContentView(scrollPage(page));
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to open the question editor", exception);
            showDatabaseError(exception);
        }
    }

    private void showQuestionEditor(QuestionDatabase.Subject subject) {
        selectedSubject = subject;
        screen = "questionEditor";
        try {
            LinearLayout page = page();
            page.addView(button(
                    "‹   К дисциплине",
                    WHITE,
                    BLUE,
                    () -> showSubject(subject)
            ));
            page.addView(space(20));
            page.addView(label("Редактор вопросов", 26, INK, true));
            page.addView(space(6));
            page.addView(label(subject.title, 14, MUTED, false));
            page.addView(space(14));

            List<QuestionDatabase.Question> subjectQuestions = database.getQuestions(subject.id);
            for (int i = 0; i < subjectQuestions.size(); i++) {
                QuestionDatabase.Question question = subjectQuestions.get(i);
                page.addView(button(
                        (i + 1) + ". " + question.text,
                        WHITE,
                        INK,
                        () -> editQuestion(subject, question)
                ), matchWrap());
                page.addView(space(7));
            }
            setContentView(scrollPage(page));
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to load questions for editing", exception);
            showDatabaseError(exception);
        }
    }

    private void editQuestion(QuestionDatabase.Subject subject, QuestionDatabase.Question question) {
        screen = "editQuestion";
        LinearLayout page = page();
        page.addView(button("‹   К списку вопросов", WHITE, BLUE, () -> showQuestionEditor(subject)));
        page.addView(space(18));
        page.addView(label("Редактор вопроса", 25, INK, true));
        page.addView(space(12));
        EditText questionText = editorField("Вопрос", question.text);
        page.addView(questionText, matchWrap());
        page.addView(space(10));

        List<EditText> answerFields = new ArrayList<>();
        RadioGroup correctAnswer = new RadioGroup(this);
        correctAnswer.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < question.answers.size(); i++) {
            EditText answerField = editorField("Вариант " + (i + 1), question.answers.get(i).text);
            answerFields.add(answerField);
            page.addView(answerField, matchWrap());
            RadioButton radio = new RadioButton(this);
            radio.setText("Правильный вариант " + (i + 1));
            radio.setId(View.generateViewId());
            correctAnswer.addView(radio);
            if (question.answers.get(i).correct) {
                correctAnswer.check(radio.getId());
            }
        }
        page.addView(correctAnswer, matchWrap());
        page.addView(space(10));
        EditText explanation = editorField("Пояснение", question.explanation);
        page.addView(explanation, matchWrap());
        page.addView(space(14));
        page.addView(button("Сохранить вопрос", BLUE, WHITE, () -> {
            int selectedId = correctAnswer.getCheckedRadioButtonId();
            int correctIndex = -1;
            for (int i = 0; i < correctAnswer.getChildCount(); i++) {
                if (correctAnswer.getChildAt(i).getId() == selectedId) {
                    correctIndex = i;
                    break;
                }
            }
            List<String> answers = new ArrayList<>();
            for (EditText field : answerFields) {
                answers.add(field.getText().toString());
            }
            try {
                database.updateQuestion(
                        question,
                        questionText.getText().toString(),
                        explanation.getText().toString(),
                        answers,
                        correctIndex
                );
                Toast.makeText(this, "Вопрос сохранён.", Toast.LENGTH_SHORT).show();
                showQuestionEditor(subject);
            } catch (IllegalArgumentException exception) {
                Toast.makeText(this, exception.getMessage(), Toast.LENGTH_SHORT).show();
            } catch (IOException | RuntimeException exception) {
                Log.e(TAG, "Unable to save the edited question", exception);
                showDatabaseError(exception);
            }
        }), matchWrap());
        setContentView(scrollPage(page));
    }

    private EditText editorField(String hint, String value) {
        EditText field = new EditText(this);
        field.setText(value);
        field.setHint(hint);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setTextSize(15);
        field.setPadding(dp(14), dp(12), dp(14), dp(12));
        field.setMinHeight(dp(52));
        field.setBackground(roundRect(WHITE, Color.rgb(217, 226, 239), 12));
        return field;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(WHITE, 0, 16));
        return card;
    }

    private LinearLayout statCard(String value, String caption) {
        LinearLayout card = card();
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.addView(label(value, 24, BLUE, true));
        card.addView(space(2));
        card.addView(label(caption, 12, MUTED, false));
        return card;
    }

    private TextView label(String value, int sizeSp, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(sizeSp);
        text.setTextColor(color);
        if (bold) {
            text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        text.setIncludeFontPadding(true);
        return text;
    }

    private TextView multilineLabel(String value, int sizeSp, int color, boolean bold) {
        TextView text = label(value, sizeSp, color, bold);
        text.setSingleLine(false);
        text.setMaxLines(Integer.MAX_VALUE);
        text.setEllipsize(null);
        text.setHorizontallyScrolling(false);
        text.setLineSpacing(dp(2), 1f);
        return text;
    }

    private TextView button(String value, int background, int foreground) {
        TextView text = label(value, 14, foreground, true);
        text.setGravity(Gravity.CENTER);
        text.setPadding(dp(15), dp(11), dp(15), dp(11));
        text.setBackground(roundRect(background, background == WHITE ? Color.rgb(217, 226, 239) : 0, 12));
        text.setClickable(true);
        text.setFocusable(true);
        return text;
    }

    private TextView button(String value, int background, int foreground, Runnable action) {
        TextView text = button(value, background, foreground);
        text.setOnClickListener(view -> action.run());
        return text;
    }

    private GradientDrawable roundRect(int fill, int stroke, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (stroke != 0) {
            drawable.setStroke(dp(1), stroke);
        }
        return drawable;
    }

    private View space(int heightDp) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(heightDp)
        ));
        return view;
    }

    private View spaceWidth(int widthDp) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(widthDp), 1));
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
    }

    private LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt(STATE_PENDING_DOCUMENT_INDEX, pendingDocumentIndex);
        if (pendingCameraUri != null) {
            outState.putString(STATE_PENDING_CAMERA_URI, pendingCameraUri.toString());
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if ("directAccess".equals(screen)) {
            if ("profile".equals(applicationState().getString("access_return", "formalities"))) {
                showProfile();
            } else {
                saveApplicationStep("formalities");
            }
        } else if ("documents".equals(screen)) {
            saveApplicationStep("formalities");
        } else if ("phone".equals(screen)) {
            saveApplicationStep("documents");
        } else if ("manualPhone".equals(screen)) {
            saveApplicationStep("phone");
        } else if ("birthDate".equals(screen)) {
            saveApplicationStep("phone");
        } else if ("password".equals(screen)) {
            saveApplicationStep("birthDate");
        } else if ("agreement".equals(screen)) {
            saveApplicationStep("password");
        } else if ("status".equals(screen)) {
            String destination = applicationState().getString("status_return", "agreement");
            if ("profile".equals(destination)) {
                showProfile();
            } else {
                showAgreement();
            }
        } else if ("quiz".equals(screen)) {
            showSubject(selectedSubject);
        } else if ("result".equals(screen)) {
            try {
                showHome();
            } catch (IOException exception) {
                showDatabaseError(exception);
            }
        } else if ("review".equals(screen)) {
            renderResult();
        } else if ("testSetup".equals(screen)) {
            showSubject(selectedSubject);
        } else if ("quizHistory".equals(screen)) {
            showSubject(selectedSubject);
        } else if ("questionEditorPicker".equals(screen)) {
            showProfile();
        } else if ("editQuestion".equals(screen)) {
            showQuestionEditor(selectedSubject);
        } else if ("questionEditor".equals(screen)) {
            showSubject(selectedSubject);
        } else if ("subject".equals(screen) || "error".equals(screen)) {
            try {
                showHome();
            } catch (IOException exception) {
                showDatabaseError(exception);
            }
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
