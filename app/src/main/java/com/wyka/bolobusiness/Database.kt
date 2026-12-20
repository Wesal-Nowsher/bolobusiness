package com.wyka.bolobusiness
import androidx.room.*
import kotlinx.coroutines.flow.Flow
@Entity(tableName="customers",indices=[Index(value=["name"])])
data class Customer(@PrimaryKey(autoGenerate=true) val id:Long=0,val name:String,val phone:String="",val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="orders",foreignKeys=[ForeignKey(entity=Customer::class,parentColumns=["id"],childColumns=["customerId"],onDelete=ForeignKey.RESTRICT)],indices=[Index("customerId")])
data class Order(@PrimaryKey(autoGenerate=true) val id:Long=0,val customerId:Long,val description:String,val totalFils:Long,val deliveryDate:String="",val status:String="Pending",val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="payments",foreignKeys=[ForeignKey(entity=Customer::class,parentColumns=["id"],childColumns=["customerId"],onDelete=ForeignKey.RESTRICT)],indices=[Index("customerId")])
data class Payment(@PrimaryKey(autoGenerate=true) val id:Long=0,val customerId:Long,val amountFils:Long,val note:String="",val createdAt:Long=System.currentTimeMillis())
@Dao interface BusinessDao {
 @Query("SELECT * FROM customers ORDER BY name") fun customers():Flow<List<Customer>>
 @Query("SELECT * FROM orders ORDER BY createdAt DESC") fun orders():Flow<List<Order>>
 @Query("SELECT * FROM payments ORDER BY createdAt DESC") fun payments():Flow<List<Payment>>
 @Query("SELECT * FROM customers WHERE lower(name)=lower(:name) LIMIT 1") suspend fun findCustomer(name:String):Customer?
 @Insert suspend fun insertCustomer(customer:Customer):Long
 @Insert suspend fun insertOrder(order:Order):Long
 @Insert suspend fun insertPayment(payment:Payment):Long
}
@Database(entities=[Customer::class,Order::class,Payment::class],version=1,exportSchema=false)
abstract class BusinessDatabase:RoomDatabase(){abstract fun dao():BusinessDao}
fun fils(bhd:String):Long? {
 val v=bhd.trim().toBigDecimalOrNull() ?: return null
 if(v.signum()<0 || v.scale()>3 || v>java.math.BigDecimal("10000000"))return null
 return try{v.movePointRight(3).longValueExact()}catch(_:Exception){null}
}
fun money(value:Long):String="%.3f BHD".format(java.util.Locale.US,value/1000.0)
