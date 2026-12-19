# Applied to every app that includes :core.

# Conversations and messages are written out with Gson (Conversation.toString(), toConversation(),
# the category-probability columns) and with Java serialisation (intent extras). Notifications posted
# by an earlier version still carry JSON using the original field names after an update, and a
# renamed or trimmed class would also change the serialVersionUID, so keep their exact shape.
-keep class com.bruhascended.core.db.** { *; }
