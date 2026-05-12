package common;

import java.io.Serializable;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Message.java — Shared data model sent between client and server.
 *
 * This class is Serializable so it can be sent over ObjectOutputStream /
 * ObjectInputStream (Java's built-in object serialization over TCP).
 *
 * Every feature (broadcast, private, file transfer, emoji) is encoded
 * inside a Message so the server only ever reads one type of object.
 */
public class Message implements Serializable {

    // Java requires this when using Serializable — keeps versions compatible
    private static final long serialVersionUID = 1L;

    // ── Message types ──────────────────────────────────────────────────────
  public enum Type {
    BROADCAST,
    PRIVATE,
    JOIN,
    LEAVE,
    SERVER_INFO,
    FILE_TRANSFER,
    USER_LIST,
    ADMIN_UPDATE,
    HISTORY_LOAD    // carries group chat history to a newly joined client
}

    // ── Fields ─────────────────────────────────────────────────────────────
    private final Type   type;          // What kind of message this is
    private final String sender;        // Username of the sender
    private final String receiver;      // Target username (null = everyone)
    private final String content;       // Text content of the message
    private final String timestamp;     // Human-readable time string
    private       byte[] fileData;      // Binary payload for file transfers
    private       String fileName;      // Original file name for transfers

    // ── Constructor ────────────────────────────────────────────────────────
    /**
     * General-purpose constructor.
     *
     * @param type     Message category (BROADCAST, PRIVATE, etc.)
     * @param sender   Who is sending this message
     * @param receiver Who should receive it (null means everyone)
     * @param content  The text body
     */
    public Message(Type type, String sender, String receiver, String content) {
        this.type      = type;
        this.sender    = sender;
        this.receiver  = receiver;
        this.content   = content;
        // Capture send time in "hh:mm a" format, e.g. "10:32 AM"
        this.timestamp = LocalTime.now()
                                  .format(DateTimeFormatter.ofPattern("hh:mm a"));
    }

    // ── Getters ────────────────────────────────────────────────────────────
    public Type   getType()      { return type; }
    public String getSender()    { return sender; }
    public String getReceiver()  { return receiver; }
    public String getContent()   { return content; }
    public String getTimestamp() { return timestamp; }
    public byte[] getFileData()  { return fileData; }
    public String getFileName()  { return fileName; }

    // ── File helpers ───────────────────────────────────────────────────────
    /** Attach binary file bytes and the original filename to this message. */
    public void setFileData(byte[] fileData, String fileName) {
        this.fileData = fileData;
        this.fileName = fileName;
    }

    // ── Display helper ─────────────────────────────────────────────────────
    /**
     * Returns the formatted string shown in the chat area.
     * Example: "[10:32 AM] Alice: Hello 😊"
     */
    public String toDisplayString() {
        String base = "[" + timestamp + "] " + sender + ": " + content;
        return applyEmojiSubstitutions(base);
    }

    /**
     * Replaces common text emoticons/shortcuts with Unicode emoji.
     * This runs on the display string so ALL clients see emoji.
     */
    public static String applyEmojiSubstitutions(String text) {
        // Map text shortcodes → emoji characters
        return text
            .replace(":)",  "😊")
            .replace(":(",  "😢")
            .replace(":D",  "😄")
            .replace(";)",  "😉")
            .replace(":P",  "😛")
            .replace(":o",  "😮")
            .replace(":O",  "😮")
            .replace("<3",  "❤️")
            .replace(":+1:", "👍")
            .replace(":-1:", "👎")
            .replace(":fire:", "🔥")
            .replace(":wave:", "👋")
            .replace(":star:", "⭐");
    }

    @Override
    public String toString() {
        return "Message{type=" + type + ", sender=" + sender
             + ", receiver=" + receiver + ", content=" + content + "}";
    }
}