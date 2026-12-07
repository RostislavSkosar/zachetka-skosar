package ru.zachetka.nativeapp;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

final class QuestionDatabase implements AutoCloseable {
    private static final String DATABASE_NAME = "zachetka_seed.sqlite";

    private final Context context;
    private SQLiteDatabase database;

    QuestionDatabase(Context context) {
        this.context = context.getApplicationContext();
    }

    SQLiteDatabase open() throws IOException {
        if (database != null && database.isOpen()) {
            return database;
        }

        File databaseFile = context.getDatabasePath(DATABASE_NAME);
        if (!databaseFile.isFile() || databaseFile.length() == 0) {
            copyDatabase(databaseFile);
        }

        database = SQLiteDatabase.openDatabase(
                databaseFile.getAbsolutePath(),
                null,
                SQLiteDatabase.OPEN_READWRITE
        );
        database.setForeignKeyConstraintsEnabled(true);
        database.execSQL(
                "CREATE TABLE IF NOT EXISTS study_attempts (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "question_id TEXT NOT NULL REFERENCES questions(id)," +
                        "selected_answer_id TEXT NOT NULL REFERENCES answers(id)," +
                        "is_correct INTEGER NOT NULL CHECK(is_correct IN (0,1))," +
                        "attempted_at INTEGER NOT NULL)"
        );
        database.execSQL(
                "CREATE TABLE IF NOT EXISTS study_sessions (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "subject_id TEXT NOT NULL REFERENCES subjects(id)," +
                        "mode TEXT NOT NULL," +
                        "status TEXT NOT NULL CHECK(status IN ('in_progress','completed','abandoned'))," +
                        "started_at INTEGER NOT NULL," +
                        "finished_at INTEGER," +
                        "current_position INTEGER NOT NULL DEFAULT 0," +
                        "total_questions INTEGER NOT NULL," +
                        "correct_answers INTEGER NOT NULL DEFAULT 0)"
        );
        database.execSQL(
                "CREATE TABLE IF NOT EXISTS study_session_questions (" +
                        "session_id INTEGER NOT NULL REFERENCES study_sessions(id) ON DELETE CASCADE," +
                        "position INTEGER NOT NULL," +
                        "question_id TEXT NOT NULL REFERENCES questions(id)," +
                        "selected_answer_id TEXT REFERENCES answers(id)," +
                        "PRIMARY KEY(session_id, position))"
        );
        return database;
    }

    int getTotalQuestionCount() throws IOException {
        try (Cursor cursor = open().rawQuery("SELECT COUNT(*) FROM questions", null)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    int getAnsweredQuestionCount(String subjectId) throws IOException {
        String selection = subjectId == null ? "" : "WHERE qs.subject_id = ?";
        String[] args = subjectId == null ? null : new String[]{subjectId};
        String sql = "SELECT COUNT(DISTINCT a.question_id) " +
                "FROM study_attempts a " +
                "JOIN questions q ON q.id = a.question_id " +
                "JOIN question_sets qs ON qs.id = q.set_id " + selection;
        try (Cursor cursor = open().rawQuery(sql, args)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    List<Subject> getSubjects(int semesterId, String search) throws IOException {
        List<Subject> subjects = new ArrayList<>();
        String query = search == null ? "" : search.trim();
        String semesterFilter = semesterId <= 0 ? "" : "s.semester_id = ? AND ";
        String sql = "SELECT s.id, s.semester_id, s.code, s.title, s.kind, " +
                "COUNT(DISTINCT q.id) AS question_count, " +
                "GROUP_CONCAT(DISTINCT a.assessment) AS assessments " +
                "FROM subjects s " +
                "LEFT JOIN assessments a ON a.subject_id = s.id " +
                "LEFT JOIN question_sets qs ON qs.subject_id = s.id " +
                "LEFT JOIN questions q ON q.set_id = qs.id " +
                "WHERE " + semesterFilter + "s.title LIKE ? " +
                "GROUP BY s.id " +
                "ORDER BY s.title COLLATE NOCASE";
        String[] args = semesterId <= 0
                ? new String[]{"%" + query + "%"}
                : new String[]{String.valueOf(semesterId), "%" + query + "%"};
        try (Cursor cursor = open().rawQuery(
                sql, args
        )) {
            while (cursor.moveToNext()) {
                subjects.add(new Subject(
                        cursor.getString(0),
                        cursor.getInt(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.getInt(5),
                        cursor.getString(6)
                ));
            }
        }
        return subjects;
    }

    Subject getSubject(String subjectId) throws IOException {
        for (Subject subject : getSubjects(0, "")) {
            if (subject.id.equals(subjectId)) {
                return subject;
            }
        }
        return null;
    }

    List<Question> getQuestions(String subjectId) throws IOException {
        List<Question> questions = new ArrayList<>();
        String sql = "SELECT q.id, q.text, q.explanation " +
                "FROM questions q " +
                "JOIN question_sets qs ON qs.id = q.set_id " +
                "WHERE qs.subject_id = ? ORDER BY q.id";
        try (Cursor cursor = open().rawQuery(sql, new String[]{subjectId})) {
            while (cursor.moveToNext()) {
                Question question = new Question(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2)
                );
                question.answers.addAll(getAnswers(question.id));
                if (question.answers.size() != 4) {
                    throw new SQLiteException("Question " + question.id + " must have four answers");
                }
                int correctCount = 0;
                for (Answer answer : question.answers) {
                    if (answer.correct) {
                        correctCount++;
                    }
                }
                if (correctCount != 1) {
                    throw new SQLiteException("Question " + question.id + " must have one correct answer");
                }
                questions.add(question);
            }
        }
        return questions;
    }

    void recordAttempt(long sessionId, int position, Question question, Answer answer) throws IOException {
        ContentValues values = new ContentValues();
        values.put("question_id", question.id);
        values.put("selected_answer_id", answer.id);
        values.put("is_correct", answer.correct ? 1 : 0);
        values.put("attempted_at", System.currentTimeMillis());
        SQLiteDatabase db = open();
        db.beginTransaction();
        try {
            db.insertOrThrow("study_attempts", null, values);
            ContentValues selection = new ContentValues();
            selection.put("selected_answer_id", answer.id);
            int updated = db.update(
                    "study_session_questions",
                    selection,
                    "session_id = ? AND position = ?",
                    new String[]{String.valueOf(sessionId), String.valueOf(position)}
            );
            if (updated != 1) {
                throw new SQLiteException("Unable to save the answer for this test");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    long startQuizSession(String subjectId, String mode, List<Question> questions) throws IOException {
        if (questions.isEmpty()) {
            throw new SQLiteException("A test must contain at least one question");
        }
        SQLiteDatabase db = open();
        db.beginTransaction();
        try {
            ContentValues abandoned = new ContentValues();
            abandoned.put("status", "abandoned");
            abandoned.put("finished_at", System.currentTimeMillis());
            db.update("study_sessions", abandoned, "status = ?", new String[]{"in_progress"});

            ContentValues session = new ContentValues();
            session.put("subject_id", subjectId);
            session.put("mode", mode);
            session.put("status", "in_progress");
            session.put("started_at", System.currentTimeMillis());
            session.put("current_position", 0);
            session.put("total_questions", questions.size());
            long sessionId = db.insertOrThrow("study_sessions", null, session);

            for (int position = 0; position < questions.size(); position++) {
                ContentValues item = new ContentValues();
                item.put("session_id", sessionId);
                item.put("position", position);
                item.put("question_id", questions.get(position).id);
                db.insertOrThrow("study_session_questions", null, item);
            }
            db.setTransactionSuccessful();
            return sessionId;
        } finally {
            db.endTransaction();
        }
    }

    QuizSession getActiveQuizSession() throws IOException {
        SQLiteDatabase db = open();
        try (Cursor cursor = db.rawQuery(
                "SELECT id, subject_id, mode, current_position, total_questions " +
                        "FROM study_sessions WHERE status = 'in_progress' " +
                        "ORDER BY started_at DESC LIMIT 1",
                null
        )) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            long id = cursor.getLong(0);
            List<SessionQuestion> questions = new ArrayList<>();
            try (Cursor items = db.rawQuery(
                    "SELECT question_id, selected_answer_id FROM study_session_questions " +
                            "WHERE session_id = ? ORDER BY position",
                    new String[]{String.valueOf(id)}
            )) {
                while (items.moveToNext()) {
                    questions.add(new SessionQuestion(items.getString(0), items.getString(1)));
                }
            }
            return new QuizSession(
                    id,
                    cursor.getString(1),
                    cursor.getString(2),
                    cursor.getInt(3),
                    "in_progress",
                    cursor.getInt(4),
                    0,
                    questions
            );
        }
    }

    List<QuizResult> getRecentQuizResults(String subjectId) throws IOException {
        List<QuizResult> results = new ArrayList<>();
        try (Cursor cursor = open().rawQuery(
                "SELECT id, mode, started_at, finished_at, total_questions, correct_answers " +
                        "FROM study_sessions WHERE subject_id = ? AND status = 'completed' " +
                        "ORDER BY finished_at DESC LIMIT 20",
                new String[]{subjectId}
        )) {
            while (cursor.moveToNext()) {
                results.add(new QuizResult(
                        cursor.getLong(0),
                        cursor.getString(1),
                        cursor.getLong(2),
                        cursor.getLong(3),
                        cursor.getInt(4),
                        cursor.getInt(5)
                ));
            }
        }
        return results;
    }

    QuizSession getCompletedQuizSession(long sessionId) throws IOException {
        SQLiteDatabase db = open();
        try (Cursor cursor = db.rawQuery(
                "SELECT subject_id, mode, current_position, total_questions, correct_answers " +
                        "FROM study_sessions WHERE id = ? AND status = 'completed'",
                new String[]{String.valueOf(sessionId)}
        )) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            List<SessionQuestion> questions = new ArrayList<>();
            try (Cursor items = db.rawQuery(
                    "SELECT question_id, selected_answer_id FROM study_session_questions " +
                            "WHERE session_id = ? ORDER BY position",
                    new String[]{String.valueOf(sessionId)}
            )) {
                while (items.moveToNext()) {
                    questions.add(new SessionQuestion(items.getString(0), items.getString(1)));
                }
            }
            return new QuizSession(
                    sessionId,
                    cursor.getString(0),
                    cursor.getString(1),
                    cursor.getInt(2),
                    "completed",
                    cursor.getInt(3),
                    cursor.getInt(4),
                    questions
            );
        }
    }

    void setQuizPosition(long sessionId, int position) throws IOException {
        ContentValues values = new ContentValues();
        values.put("current_position", position);
        int updated = open().update(
                "study_sessions",
                values,
                "id = ? AND status = 'in_progress'",
                new String[]{String.valueOf(sessionId)}
        );
        if (updated != 1) {
            throw new SQLiteException("Unable to save the test position");
        }
    }

    void completeQuizSession(long sessionId, int correctAnswers) throws IOException {
        ContentValues values = new ContentValues();
        values.put("status", "completed");
        values.put("finished_at", System.currentTimeMillis());
        values.put("correct_answers", correctAnswers);
        int updated = open().update(
                "study_sessions",
                values,
                "id = ? AND status = 'in_progress'",
                new String[]{String.valueOf(sessionId)}
        );
        if (updated != 1) {
            throw new SQLiteException("Unable to save the completed test result");
        }
    }

    void abandonQuizSession(long sessionId) throws IOException {
        ContentValues values = new ContentValues();
        values.put("status", "abandoned");
        values.put("finished_at", System.currentTimeMillis());
        open().update(
                "study_sessions",
                values,
                "id = ? AND status = 'in_progress'",
                new String[]{String.valueOf(sessionId)}
        );
    }

    List<String> getIncorrectQuestionIds(String subjectId) throws IOException {
        List<String> questionIds = new ArrayList<>();
        String sql = "SELECT DISTINCT a.question_id " +
                "FROM study_attempts a " +
                "JOIN questions q ON q.id = a.question_id " +
                "JOIN question_sets qs ON qs.id = q.set_id " +
                "WHERE a.is_correct = 0 AND qs.subject_id = ? " +
                "ORDER BY a.question_id";
        try (Cursor cursor = open().rawQuery(sql, new String[]{subjectId})) {
            while (cursor.moveToNext()) {
                questionIds.add(cursor.getString(0));
            }
        }
        return questionIds;
    }

    SubjectStats getSubjectStats(String subjectId) throws IOException {
        int correctlyAnswered = 0;
        int attemptedQuestions = 0;
        int completedTests = 0;
        int lastTestCorrect = 0;
        int lastTestTotal = 0;
        try (Cursor attempts = open().rawQuery(
                "SELECT COUNT(DISTINCT CASE WHEN a.is_correct = 1 THEN a.question_id END), " +
                        "COUNT(DISTINCT a.question_id) " +
                        "FROM study_attempts a " +
                        "JOIN questions q ON q.id = a.question_id " +
                        "JOIN question_sets qs ON qs.id = q.set_id " +
                        "WHERE qs.subject_id = ?",
                new String[]{subjectId}
        )) {
            if (attempts.moveToFirst()) {
                correctlyAnswered = attempts.getInt(0);
                attemptedQuestions = attempts.getInt(1);
            }
        }
        try (Cursor sessions = open().rawQuery(
                "SELECT correct_answers, total_questions FROM study_sessions " +
                        "WHERE subject_id = ? AND status = 'completed' " +
                        "ORDER BY finished_at DESC LIMIT 1",
                new String[]{subjectId}
        )) {
            if (sessions.moveToFirst()) {
                completedTests = (int) DatabaseUtils.longForQuery(
                        open(),
                        "SELECT COUNT(*) FROM study_sessions WHERE subject_id = ? AND status = 'completed'",
                        new String[]{subjectId}
                );
                lastTestCorrect = sessions.getInt(0);
                lastTestTotal = sessions.getInt(1);
            }
        }
        return new SubjectStats(
                correctlyAnswered,
                attemptedQuestions,
                completedTests,
                lastTestCorrect,
                lastTestTotal
        );
    }

    void updateQuestion(Question question, String text, String explanation, List<String> answerTexts,
                        int correctAnswerIndex) throws IOException {
        if (text.trim().isEmpty() || answerTexts.size() != 4
                || correctAnswerIndex < 0 || correctAnswerIndex >= answerTexts.size()) {
            throw new IllegalArgumentException("Complete the question and all four answers");
        }
        for (String answerText : answerTexts) {
            if (answerText.trim().isEmpty()) {
                throw new IllegalArgumentException("All four answer choices are required");
            }
        }

        SQLiteDatabase db = open();
        db.beginTransaction();
        try {
            ContentValues questionValues = new ContentValues();
            questionValues.put("text", text.trim());
            questionValues.put("explanation", explanation.trim());
            int questionUpdated = db.update(
                    "questions", questionValues, "id = ?", new String[]{question.id}
            );
            if (questionUpdated != 1) {
                throw new SQLiteException("Unable to update the selected question");
            }
            for (int i = 0; i < question.answers.size(); i++) {
                ContentValues answerValues = new ContentValues();
                answerValues.put("text", answerTexts.get(i).trim());
                answerValues.put("is_correct", i == correctAnswerIndex ? 1 : 0);
                int answerUpdated = db.update(
                        "answers",
                        answerValues,
                        "id = ? AND question_id = ?",
                        new String[]{question.answers.get(i).id, question.id}
                );
                if (answerUpdated != 1) {
                    throw new SQLiteException("Unable to update an answer choice");
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private List<Answer> getAnswers(String questionId) throws IOException {
        List<Answer> answers = new ArrayList<>();
        try (Cursor cursor = open().rawQuery(
                "SELECT id, text, is_correct FROM answers WHERE question_id = ? ORDER BY position",
                new String[]{questionId}
        )) {
            while (cursor.moveToNext()) {
                answers.add(new Answer(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getInt(2) == 1
                ));
            }
        }
        return answers;
    }

    private void copyDatabase(File databaseFile) throws IOException {
        File parent = databaseFile.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
            throw new IOException("Unable to create the app database directory");
        }

        File temporaryFile = new File(databaseFile.getPath() + ".tmp");
        try (InputStream input = context.getAssets().open(DATABASE_NAME);
             FileOutputStream output = new FileOutputStream(temporaryFile)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
        } catch (IOException exception) {
            if (temporaryFile.exists() && !temporaryFile.delete()) {
                exception.addSuppressed(new IOException("Unable to remove incomplete database copy"));
            }
            throw exception;
        }

        if (temporaryFile.length() == 0) {
            if (!temporaryFile.delete()) {
                throw new IOException("Unable to remove empty database copy");
            }
            throw new IOException("Bundled question database is empty");
        }

        if (databaseFile.exists() && !databaseFile.delete()) {
            throw new IOException("Unable to replace the app question database");
        }
        if (!temporaryFile.renameTo(databaseFile)) {
            throw new IOException("Unable to install the app question database");
        }
    }

    @Override
    public void close() {
        if (database != null) {
            database.close();
            database = null;
        }
    }

    static final class Subject {
        final String id;
        final int semesterId;
        final String code;
        final String title;
        final String kind;
        final int questionCount;
        final String assessments;

        Subject(
                String id,
                int semesterId,
                String code,
                String title,
                String kind,
                int questionCount,
                String assessments
        ) {
            this.id = id;
            this.semesterId = semesterId;
            this.code = code;
            this.title = title;
            this.kind = kind;
            this.questionCount = questionCount;
            this.assessments = assessments == null ? "" : assessments.replace(",", " · ");
        }
    }

    static final class Question {
        final String id;
        final String text;
        final String explanation;
        final List<Answer> answers = new ArrayList<>();

        Question(String id, String text, String explanation) {
            this.id = id;
            this.text = text;
            this.explanation = explanation;
        }
    }

    static final class Answer {
        final String id;
        final String text;
        final boolean correct;

        Answer(String id, String text, boolean correct) {
            this.id = id;
            this.text = text;
            this.correct = correct;
        }
    }

    static final class SessionQuestion {
        final String questionId;
        final String selectedAnswerId;

        SessionQuestion(String questionId, String selectedAnswerId) {
            this.questionId = questionId;
            this.selectedAnswerId = selectedAnswerId;
        }
    }

    static final class QuizSession {
        final long id;
        final String subjectId;
        final String mode;
        final int currentPosition;
        final String status;
        final int totalQuestions;
        final int correctAnswers;
        final List<SessionQuestion> questions;

        QuizSession(long id, String subjectId, String mode, int currentPosition, String status,
                    int totalQuestions, int correctAnswers, List<SessionQuestion> questions) {
            this.id = id;
            this.subjectId = subjectId;
            this.mode = mode;
            this.currentPosition = currentPosition;
            this.status = status;
            this.totalQuestions = totalQuestions;
            this.correctAnswers = correctAnswers;
            this.questions = questions;
        }
    }

    static final class QuizResult {
        final long id;
        final String mode;
        final long startedAt;
        final long finishedAt;
        final int totalQuestions;
        final int correctAnswers;

        QuizResult(long id, String mode, long startedAt, long finishedAt, int totalQuestions,
                   int correctAnswers) {
            this.id = id;
            this.mode = mode;
            this.startedAt = startedAt;
            this.finishedAt = finishedAt;
            this.totalQuestions = totalQuestions;
            this.correctAnswers = correctAnswers;
        }
    }

    static final class SubjectStats {
        final int correctlyAnsweredQuestions;
        final int attemptedQuestions;
        final int completedTests;
        final int lastTestCorrect;
        final int lastTestTotal;

        SubjectStats(int correctlyAnsweredQuestions, int attemptedQuestions, int completedTests,
                     int lastTestCorrect, int lastTestTotal) {
            this.correctlyAnsweredQuestions = correctlyAnsweredQuestions;
            this.attemptedQuestions = attemptedQuestions;
            this.completedTests = completedTests;
            this.lastTestCorrect = lastTestCorrect;
            this.lastTestTotal = lastTestTotal;
        }
    }
}
