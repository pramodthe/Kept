package app.kept.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        Note::class, NoteFts::class, Chunk::class, Embedding::class,
        GraphEntity::class, EntityAlias::class, MergeDecision::class,
        Fact::class, FactEntity::class, FactLink::class, Evidence::class, FeedbackRule::class,
        ActionItem::class, Reminder::class, AuditLog::class, Job::class, LedgerItem::class, Relation::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [androidx.room.AutoMigration(from = 1, to = 2)],  // v2: Relation table (context graph) — keeps user data
)
abstract class KeptDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun graph(): GraphDao
    abstract fun chunks(): ChunkDao
    abstract fun embeddings(): EmbeddingDao
    abstract fun jobs(): JobDao
    abstract fun retrieval(): RetrievalDao
    abstract fun ledger(): LedgerDao
    abstract fun actions(): ActionDao
    abstract fun audit(): AuditDao
    abstract fun noteEdits(): NoteEditDao
    abstract fun memory(): MemoryDao

    companion object {
        fun create(context: Context): KeptDatabase =
            Room.databaseBuilder(context, KeptDatabase::class.java, "kept.db")
                // Pre-release: schema changes wipe local data. Replace with migrations before any public build.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        fun inMemory(context: Context): KeptDatabase =
            Room.inMemoryDatabaseBuilder(context, KeptDatabase::class.java).build()
    }
}
