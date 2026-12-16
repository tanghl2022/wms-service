package org.example.controller;

import java.util.List;
import org.example.service.AccountService;
import org.example.service.AccessService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class StorageController {
    private final JdbcTemplate db;
    private final AccountService accounts;

    public StorageController(JdbcTemplate db, AccountService accounts) {
        this.db = db;
        this.accounts = accounts;
    }

    public record Slot(String area,String shelf,String cell,int row,int col,int level,
                       String box,int slot,String lot,int qty) {}
    public record Layout(int total,long located,long difference,long count,List<Slot> slots) {}

    @GetMapping("/api/system/storage/{material}")
    public Layout layout(@RequestHeader(value="Authorization",defaultValue="") String authorization,
                         @PathVariable String material) {
        if (!authorization.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            var p = accounts.resolve(authorization.substring(7));
            p.require("inventory:read");
            return db.query("""
                SELECT i.total_qty,COALESCE(SUM(s.qty) OVER(),0),COUNT(s.slot) OVER(),
                       c.area,c.shelf,c.cell,c.row_no,c.col_no,c.level_no,s.box,s.slot,s.lot,s.qty
                FROM wms_inventory i
                LEFT JOIN wms_box_slot s ON s.tenant=i.tenant AND s.warehouse=i.warehouse AND s.material=i.material_code
                LEFT JOIN wms_box b ON b.tenant=s.tenant AND b.warehouse=s.warehouse AND b.box=s.box
                LEFT JOIN wms_cell c ON c.tenant=b.tenant AND c.warehouse=b.warehouse AND c.cell=b.cell
                WHERE i.tenant=? AND i.warehouse=? AND i.material_code=?
                ORDER BY c.area,c.shelf,c.cell,s.box,s.slot LIMIT 100
                """, rs -> {
                    if (!rs.next()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                    int total=rs.getInt(1);
                    long located=rs.getLong(2), count=rs.getLong(3);
                    var slots=new java.util.ArrayList<Slot>();
                    if (count>0) do {
                        slots.add(new Slot(rs.getString(4),rs.getString(5),rs.getString(6),
                                rs.getInt(7),rs.getInt(8),rs.getInt(9),rs.getString(10),
                                rs.getInt(11),rs.getString(12),rs.getInt(13)));
                    } while(rs.next());
                    return new Layout(total,located,total-located,count,slots);
                },p.tenant(),p.warehouse(),material);
        } finally {
            AccessService.clear();
        }
    }
}
