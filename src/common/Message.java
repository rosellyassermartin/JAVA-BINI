    package common;

    import java.io.Serializable;
    import java.time.LocalTime;
    import java.time.format.DateTimeFormatter;

    public class Message implements Serializable {

        private static final long serialVersionUID = 2L;

        public enum Type {
            BROADCAST,        // Send text to ALL in same room
            PRIVATE,          // Send text to ONE specific user
            JOIN,             // Client just connected (carries username)
            LEAVE,            // Client disconnected
            SERVER_INFO,      // Server → client status/system message
            FILE_TRANSFER,    // Carries binary file data
            USER_LIST,        // Server sends updated list of online users
            ADMIN_UPDATE,     // Server → admin GUI update
            HISTORY_LOAD,     // Carries group chat history to newly joined client
            LOGIN,            // Client sends username+password; server replies ok/fail
            ROOM_ACTION,      // Create room, join room, leave room, list rooms
            TYPING            // "Alice is typing..." indicator
        }

        private final Type   type;
        private final String sender;
        private final String receiver;
        private final String content;
        private final String timestamp;
        private       byte[] fileData;
        private       String fileName;
        private       String password;
        private       String roomAction;
        private       String roomName;

        public Message(Type type, String sender, String receiver, String content) {
            this.type      = type;
            this.sender    = sender;
            this.receiver  = receiver;
            this.content   = content;
            this.timestamp = LocalTime.now()
                    .format(DateTimeFormatter.ofPattern("hh:mm a"));
        }

        public Type   getType()       { return type; }
        public String getSender()     { return sender; }
        public String getReceiver()   { return receiver; }
        public String getContent()    { return content; }
        public String getTimestamp()  { return timestamp; }
        public byte[] getFileData()   { return fileData; }
        public String getFileName()   { return fileName; }
        public String getPassword()   { return password; }
        public String getRoomAction() { return roomAction; }
        public String getRoomName()   { return roomName; }

        public void setFileData(byte[] fileData, String fileName) {
            this.fileData = fileData;
            this.fileName = fileName;
        }
        public void setPassword(String password)       { this.password   = password; }
        public void setRoomAction(String roomAction)   { this.roomAction = roomAction; }
        public void setRoomName(String roomName)       { this.roomName   = roomName; }

        public String toDisplayString() {
            String base = "[" + timestamp + "] " + sender + ": " + content;
            return applyEmojiSubstitutions(base);
        }

        public static String applyEmojiSubstitutions(String text) {
            return text
                .replace(":)",    "😊").replace(":(",    "😢")
                .replace(":D",    "😄").replace(";)",    "😉")
                .replace(":P",    "😛").replace(":o",    "😮")
                .replace(":O",    "😮").replace("<3",    "❤️")
                .replace(":+1:",  "👍").replace(":-1:", "👎")
                .replace(":fire:","🔥").replace(":wave:","👋")
                .replace(":star:","⭐");
        }

        @Override
        public String toString() {
            return "Message{type=" + type + ", sender=" + sender
                + ", receiver=" + receiver + ", content=" + content + "}";
        }
    }