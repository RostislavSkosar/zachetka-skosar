package ru.zachetka.nativeapp;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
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
        String sql = "SELECT s.id, s.semester_id, s.code, s.title, s.kind, " +
                "COUNT(DISTINCT q.id) AS question_count, " +
                "GROUP_CONCAT(DISTINCT a.assessment) AS assessments " +
                "FROM subjects s " +
                "LEFT JOIN assessments a ON a.subject_id = s.id " +
                "LEFT JOIN question_sets qs ON qs.subject_id = s.id " +
                "LEFT JOIN questions q ON q.set_id = qs.id " +
                "WHERE s.semester_id = ? AND s.title LIKE ? " +
                "GROUP BY s.id " +
                "ORDER BY s.title COLLATE NOCASE";
        try (Cursor cursor = open().rawQuery(
                sql,
                new String[]{String.valueOf(semesterId), "%" + query + "%"}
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

    void recordAttempt(Question question, Answer answer) throws IOException {
        ContentValues values = new ContentValues();
        values.put("question_id", question.id);
        values.put("selected_answer_id", answer.id);
        values.put("is_correct", answer.correct ? 1 : 0);
        values.put("attempted_at", System.currentTimeMillis());
        open().insertOrThrow("study_attempts", null, values);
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
}
