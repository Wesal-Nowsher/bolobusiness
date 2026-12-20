package com.wyka.bolobusiness
import androidx.room.*
import kotlinx.coroutines.flow.Flow
@Entity(tableName="customers",indices=[Index(value=["name"])])
data class Customer(@PrimaryKey(autoGenerate=true) val id:Long=0,val name:String,val phone:String="",val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="orders",foreignKeys=[ForeignKey(entity=Customer::class,parentColumns=["id"],childColumns=["customerId"],onDelete=ForeignKey.RESTRICT)],indices=[Index("customerId")])
data class Order(@PrimaryKey(autoGenerate=true) val id:Long=0,val customerId:Long,val description:String,val totalFils:Long,val deliveryDate:String="",val status:String="Pending",val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="payments",foreignKeys=[ForeignKey(entity=Customer::class,parentColumns=["id"],childColumns=["customerId"],onDelete=ForeignKey.RESTRICT)],indices=[Index("customerId")])
data class Payment(@PrimaryKey(autoGenerate=true) val id:Long=0,val customerId:Long,val amountFils:Long,val note:String="",val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="aliases",foreignKeys=[ForeignKey(entity=Customer::class,parentColumns=["id"],childColumns=["customerId"],onDelete=ForeignKey.CASCADE)],indices=[Index("customerId")])
data class Alias(@PrimaryKey val normalized:String,val customerId:Long)
@Entity(tableName="memories")
data class BusinessMemory(@PrimaryKey(autoGenerate=true) val id:Long=0,val history:String,val summary:String="",val question:String="",val state:String="pending",val createdAt:Long=System.currentTimeMillis())
@Dao interface BusinessDao {
 @Query("SELECT * FROM memories ORDER BY id DESC") fun memories():Flow<List<BusinessMemory>>
 @Query("SELECT * FROM memories ORDER BY id DESC") suspend fun allMemories():List<BusinessMemory>
 @Query("SELECT * FROM memories WHERE state='pending' ORDER BY id DESC LIMIT 1") suspend fun pendingMemory():BusinessMemory?
 @Insert suspend fun insertMemory(memory:BusinessMemory):Long
 @Update suspend fun updateMemory(memory:BusinessMemory)
 @Query("DELETE FROM memories") suspend fun clearMemories()
 @Query("SELECT * FROM customers") suspend fun allCustomers():List<Customer>
 @Query("SELECT * FROM orders") suspend fun allOrders():List<Order>
 @Query("SELECT * FROM payments") suspend fun allPayments():List<Payment>
 @Query("SELECT * FROM aliases") suspend fun allAliases():List<Alias>
 @Query("SELECT * FROM aliases WHERE normalized=:name") suspend fun alias(name:String):Alias?
 @Insert suspend fun insertAlias(a:Alias)
 @Query("DELETE FROM payments") suspend fun clearPayments()
 @Query("DELETE FROM orders") suspend fun clearOrders()
 @Query("DELETE FROM aliases") suspend fun clearAliases()
 @Query("DELETE FROM customers") suspend fun clearCustomers()
 @Query("SELECT * FROM customers WHERE id=:id") suspend fun customer(id:Long):Customer?

 @Query("SELECT * FROM customers ORDER BY name") fun customers():Flow<List<Customer>>
 @Query("SELECT * FROM orders ORDER BY createdAt DESC") fun orders():Flow<List<Order>>
 @Query("SELECT * FROM payments ORDER BY createdAt DESC") fun payments():Flow<List<Payment>>
 @Query("SELECT * FROM customers WHERE lower(name)=lower(:name) LIMIT 1") suspend fun findCustomer(name:String):Customer?
 @Insert suspend fun insertCustomer(customer:Customer):Long
 @Insert suspend fun insertOrder(order:Order):Long
 @Insert suspend fun insertPayment(payment:Payment):Long
}
@Database(entities=[Customer::class,Order::class,Payment::class,Alias::class,BusinessMemory::class],version=3,exportSchema=false)
abstract class BusinessDatabase:RoomDatabase(){abstract fun dao():BusinessDao}
fun fils(bhd:String):Long? {
 val v=bhd.trim().toBigDecimalOrNull() ?: return null
 if(v.signum()<0 || v.scale()>3 || v>java.math.BigDecimal("10000000"))return null
 return try{v.movePointRight(3).longValueExact()}catch(_:Exception){null}
}
fun money(value:Long):String="%.3f BHD".format(java.util.Locale.US,value/1000.0)

fun normalizedName(s:String):String=java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT)
 .replace(Regex("\\p{M}"),"").replace('أ','ا').replace('إ','ا').replace('آ','ا').replace('ي','ی').replace('ك','ک').replace("ـ","").trim().replace(Regex("\\s+")," ")
val migration1to2=object:androidx.room.migration.Migration(1,2){
 override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase){
  db.execSQL("CREATE TABLE IF NOT EXISTS aliases (normalized TEXT NOT NULL PRIMARY KEY, customerId INTEGER NOT NULL, FOREIGN KEY(customerId) REFERENCES customers(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
  db.execSQL("CREATE INDEX IF NOT EXISTS index_aliases_customerId ON aliases(customerId)")
 }
}
 
val migration2to3=object:androidx.room.migration.Migration(2,3){
 override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase){
  db.execSQL("CREATE TABLE IF NOT EXISTS memories (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, history TEXT NOT NULL, summary TEXT NOT NULL, question TEXT NOT NULL, state TEXT NOT NULL, createdAt INTEGER NOT NULL)")
 }
}
