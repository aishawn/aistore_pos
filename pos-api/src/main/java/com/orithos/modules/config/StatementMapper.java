package com.orithos.modules.config;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface StatementMapper {

    @Select("SELECT * FROM statement WHERE outlet_id = #{outletId} ORDER BY id DESC")
    List<Statement> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM statement WHERE id = #{id} AND outlet_id = #{outletId}")
    Statement findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO statement (name, components, signature, reply_to, subject, outlet_id) "
            + "VALUES (#{name}, #{components}, #{signature}, #{replyTo}, #{subject}, #{outletId})")
    int insert(Statement s);

    @Update("UPDATE statement SET name=#{s.name}, components=#{s.components}, signature=#{s.signature}, "
            + "reply_to=#{s.replyTo}, subject=#{s.subject} WHERE id=#{s.id} AND outlet_id=#{outletId}")
    int update(@Param("s") Statement s, @Param("outletId") Long outletId);

    @Delete("DELETE FROM statement WHERE id=#{id} AND outlet_id=#{outletId}")
    int delete(@Param("id") Long id, @Param("outletId") Long outletId);
}
