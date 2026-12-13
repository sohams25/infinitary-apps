# The widget's Glance brings WorkManager 2.7, whose Room 2.2 rules keep each generated database class by name but not
# its constructor. R8's full mode then drops WorkDatabase_Impl's constructor, Room cannot create it, and the release
# build crashes as it starts.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
