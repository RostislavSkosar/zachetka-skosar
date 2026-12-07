package ru.zachetka.nativeapp;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MainActivity extends Activity {
    private static final String TAG = "ZachetkaNative";
    private static final int BLUE = Color.rgb(11, 94, 215);
    private static final int INK = Color.rgb(23, 43, 77);
    private static final int MUTED = Color.rgb(100, 116, 139);
    private static final int CANVAS = Color.rgb(234, 240, 248);
    private static final int WHITE = Color.WHITE;
    private static final int GREEN = Color.rgb(21, 128, 61);
    private static final int PALE_GREEN = Color.rgb(220, 252, 231);
    private static final int RED = Color.rgb(185, 28, 28);
    private static final int PALE_RED = Color.rgb(254, 226, 226);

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(CANVAS);
        getWindow().setNavigationBarColor(CANVAS);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );
        database = new QuestionDatabase(this);
        try {
            database.open();
            showHome();
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to initialize the question database", exception);
            showDatabaseError();
        }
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

        ScrollView semesterScroll = new ScrollView(this);
        semesterScroll.setHorizontalScrollBarEnabled(false);
        semesterScroll.setFillViewport(false);
        LinearLayout semesters = new LinearLayout(this);
        semesters.setOrientation(LinearLayout.HORIZONTAL);
        for (int semester = 1; semester <= 8; semester++) {
            final int semesterId = semester;
            TextView chip = button(
                    String.valueOf(semester),
                    semester == selectedSemester ? BLUE : WHITE,
                    semester == selectedSemester ? WHITE : INK
            );
            chip.setMinWidth(dp(46));
            chip.setContentDescription("Семестр " + semester);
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
        semesterScroll.addView(semesters);
        page.addView(semesterScroll, matchWrap());
        page.addView(space(18));

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.addView(label("Дисциплины", 20, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(label(selectedSemester + " семестр", 13, MUTED, false));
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

        setContentView(scrollPage(page));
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
            page.addView(button("Начать тренировку", BLUE, WHITE, this::startQuiz), matchWrap());
            page.addView(space(14));
            page.addView(label(
                    "Вопросы являются тренировочными и не заменяют официальные материалы курса.",
                    13,
                    MUTED,
                    false
            ));
            setContentView(scrollPage(page));
        } catch (IOException exception) {
            showDatabaseError(exception);
        }
    }

    private void startQuiz() {
        if (selectedSubject == null) {
            return;
        }
        try {
            questions = database.getQuestions(selectedSubject.id);
            if (questions.isEmpty()) {
                Toast.makeText(this, "Для этой дисциплины пока нет вопросов.", Toast.LENGTH_SHORT).show();
                return;
            }
            Collections.shuffle(questions);
            questionIndex = 0;
            correctAnswers = 0;
            selectedAnswerIndex = -1;
            renderQuestion();
        } catch (IOException | RuntimeException exception) {
            Log.e(TAG, "Unable to load quiz questions", exception);
            showDatabaseError(exception);
        }
    }

    private void renderQuestion() {
        screen = "quiz";
        QuestionDatabase.Question question = questions.get(questionIndex);
        LinearLayout page = page();
        page.addView(button("‹   Выйти из тренировки", WHITE, BLUE, () -> showSubject(selectedSubject)));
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
        progress.setProgress(questionIndex + (selectedAnswerIndex >= 0 ? 1 : 0));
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

        for (int i = 0; i < question.answers.size(); i++) {
            final int answerIndex = i;
            QuestionDatabase.Answer answer = question.answers.get(i);
            int background = WHITE;
            int foreground = INK;
            if (selectedAnswerIndex >= 0 && answer.correct) {
                background = PALE_GREEN;
                foreground = GREEN;
            } else if (selectedAnswerIndex == i && !answer.correct) {
                background = PALE_RED;
                foreground = RED;
            }

            TextView answerView = button(
                    answer.text,
                    background,
                    foreground
            );
            answerView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            answerView.setPadding(dp(16), dp(15), dp(16), dp(15));
            page.addView(answerView, matchWrap());
            page.addView(space(8));
            if (selectedAnswerIndex < 0) {
                answerView.setOnClickListener(view -> chooseAnswer(answerIndex));
            }
        }

        if (selectedAnswerIndex >= 0) {
            boolean correct = question.answers.get(selectedAnswerIndex).correct;
            LinearLayout feedback = card();
            feedback.setBackground(roundRect(correct ? PALE_GREEN : PALE_RED, 0, 14));
            feedback.setPadding(dp(15), dp(14), dp(15), dp(14));
            feedback.addView(label(
                    correct ? "Верно!" : "Пока неверно",
                    15,
                    correct ? GREEN : RED,
                    true
            ));
            if (!question.explanation.isEmpty()) {
                feedback.addView(space(5));
                feedback.addView(label(question.explanation, 14, INK, false));
            }
            page.addView(space(8));
            page.addView(feedback, matchWrap());
            page.addView(space(16));
            String nextLabel = questionIndex + 1 == questions.size()
                    ? "Посмотреть результат"
                    : "Следующий вопрос";
            page.addView(button(nextLabel, BLUE, WHITE, this::nextQuestion), matchWrap());
        }
        setContentView(scrollPage(page));
    }

    private void chooseAnswer(int answerIndex) {
        if (selectedAnswerIndex >= 0) {
            return;
        }
        QuestionDatabase.Question question = questions.get(questionIndex);
        QuestionDatabase.Answer answer = question.answers.get(answerIndex);
        try {
            database.recordAttempt(question, answer);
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

    private void nextQuestion() {
        questionIndex++;
        selectedAnswerIndex = -1;
        if (questionIndex >= questions.size()) {
            renderResult();
        } else {
            renderQuestion();
        }
    }

    private void renderResult() {
        screen = "result";
        LinearLayout page = page();
        page.addView(button("‹   К дисциплине", WHITE, BLUE, () -> showSubject(selectedSubject)));
        page.addView(space(34));
        page.addView(label("ТРЕНИРОВКА ЗАВЕРШЕНА", 12, BLUE, true));
        page.addView(space(8));
        page.addView(label("Хорошая работа!", 30, INK, true));
        page.addView(space(18));

        LinearLayout result = card();
        result.setGravity(Gravity.CENTER);
        result.setPadding(dp(22), dp(26), dp(22), dp(26));
        result.addView(label(correctAnswers + " / " + questions.size(), 36, BLUE, true));
        result.addView(space(6));
        result.addView(label("правильных ответов", 15, MUTED, false));
        page.addView(result, matchWrap());
        page.addView(space(22));
        page.addView(button("Пройти ещё раз", BLUE, WHITE, this::startQuiz), matchWrap());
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
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if ("quiz".equals(screen) || "result".equals(screen)) {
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
