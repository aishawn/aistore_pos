package com.orithos.modules.ticket;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface TicketTemplateMapper {

    @Select("SELECT * FROM ticket_template WHERE outlet_id = #{outletId} ORDER BY created_at DESC, id DESC")
    List<TicketTemplate> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM ticket_template WHERE id = #{id} AND outlet_id = #{outletId}")
    TicketTemplate findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO ticket_template (name, styles, transformation_script, width, height, fonts, fields_tracked, options, outlet_id) "
            + "VALUES (#{name}, #{styles}, #{transformationScript}, #{width}, #{height}, #{fonts}, #{fieldsTracked}, #{options}, #{outletId})")
    int insert(TicketTemplate t);

    @Update("UPDATE ticket_template SET name=#{name}, styles=#{styles}, transformation_script=#{transformationScript}, "
            + "width=#{width}, height=#{height}, fonts=#{fonts}, fields_tracked=#{fieldsTracked}, options=#{options} "
            + "WHERE id=#{id} AND outlet_id=#{outletId}")
    int update(TicketTemplate t);

    @Delete("DELETE FROM ticket_template WHERE id = #{id} AND outlet_id = #{outletId}")
    int delete(@Param("id") Long id, @Param("outletId") Long outletId);
}
