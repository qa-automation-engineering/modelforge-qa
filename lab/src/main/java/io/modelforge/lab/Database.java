package io.modelforge.lab;

import io.modelforge.Json;
import java.sql.*;
import java.util.*;

/** Subject persistence. SQL names are fixed; campaign database names are validated separately. */
final class Database {
    private final String url,user,password;
    Database(String url,String user,String password){this.url=url;this.user=user;this.password=password;}
    Connection open()throws SQLException{return DriverManager.getConnection(url,user,password);}
    static List<Object> rows(Connection connection,String query)throws SQLException{
        try(var statement=connection.createStatement();var result=statement.executeQuery(query)){var rows=new ArrayList<Object>();var meta=result.getMetaData();while(result.next()){var row=new TreeMap<String,Object>();for(int i=1;i<=meta.getColumnCount();i++){Object value=result.getObject(i);if(value instanceof java.util.UUID||value instanceof java.sql.Timestamp)value=value.toString();row.put(meta.getColumnLabel(i),value);}rows.add(row);}return rows;}
    }
    void create()throws SQLException{
        try(var c=open();var s=c.createStatement()){
            s.execute("CREATE TABLE aggregate (id INTEGER PRIMARY KEY CHECK(id=1), domain TEXT NOT NULL, state TEXT NOT NULL, units BIGINT NOT NULL DEFAULT 0, price BIGINT NOT NULL DEFAULT 0, reserved BIGINT NOT NULL DEFAULT 0, periods BIGINT NOT NULL DEFAULT 0, plan TEXT NOT NULL DEFAULT 'BASIC', entitlement BOOLEAN NOT NULL DEFAULT FALSE)");
            s.execute("CREATE TABLE request_keys (request_key TEXT PRIMARY KEY, operation TEXT NOT NULL)");
            s.execute("CREATE TABLE ledger (entry_id UUID PRIMARY KEY, kind TEXT NOT NULL CHECK(kind IN ('CAPTURE','REFUND')), amount BIGINT NOT NULL)");
            s.execute("CREATE TABLE outbox (event_id UUID PRIMARY KEY, sequence BIGSERIAL UNIQUE NOT NULL, payload TEXT NOT NULL, published BOOLEAN NOT NULL DEFAULT FALSE)");
            s.execute("CREATE TABLE processed (event_id UUID PRIMARY KEY, deliveries BIGINT NOT NULL, applications BIGINT NOT NULL)");
            s.execute("CREATE TABLE projection (id INTEGER PRIMARY KEY CHECK(id=1), state TEXT NOT NULL, entitlement BOOLEAN NOT NULL, applications BIGINT NOT NULL DEFAULT 0, broker_offset BIGINT NOT NULL DEFAULT -1)");
        }
    }
    Object snapshot()throws SQLException{
        try(var c=open()){
            c.setAutoCommit(false);c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);Object data=Json.obj("aggregate",rows(c,"SELECT * FROM aggregate ORDER BY id"),"keys",rows(c,"SELECT * FROM request_keys ORDER BY request_key"),"ledger",rows(c,"SELECT * FROM ledger ORDER BY entry_id"),"outbox",rows(c,"SELECT * FROM outbox ORDER BY sequence"),"processed",rows(c,"SELECT * FROM processed ORDER BY event_id"),"projection",rows(c,"SELECT * FROM projection ORDER BY id"));c.commit();return data;
        }
    }
    static void ledger(Connection c,String kind,long amount)throws SQLException{try(var q=c.prepareStatement("INSERT INTO ledger(entry_id,kind,amount) VALUES(?,?,?)")){q.setObject(1,UUID.randomUUID());q.setString(2,kind);q.setLong(3,amount);q.executeUpdate();}}
    static long amount(Connection c,String kind)throws SQLException{try(var q=c.prepareStatement("SELECT COALESCE(SUM(amount),0) FROM ledger WHERE kind=?")){q.setString(1,kind);try(var r=q.executeQuery()){r.next();return r.getLong(1);}}}
    static void event(Connection c)throws SQLException{
        UUID id=UUID.randomUUID();Object payload=Json.obj("eventId",id.toString(),"aggregate",rows(c,"SELECT state,units,price,reserved,periods,plan,entitlement FROM aggregate WHERE id=1").getFirst());
        try(var q=c.prepareStatement("INSERT INTO outbox(event_id,payload) VALUES(?,?)")){q.setObject(1,id);q.setString(2,Json.canonical(payload));q.executeUpdate();}
    }
}
