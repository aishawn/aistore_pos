package com.orithos.modules.pushdevice;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface PushDeviceMapper {

    @Select("SELECT * FROM push_device WHERE outlet_id = #{outletId} ORDER BY created_at DESC, id DESC")
    List<PushDevice> findAll(@Param("outletId") Long outletId);

    @Select("SELECT * FROM push_device WHERE id = #{id} AND outlet_id = #{outletId}")
    PushDevice findById(@Param("id") Long id, @Param("outletId") Long outletId);

    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("INSERT INTO push_device (name, endpoint, notifications) "
            + "VALUES (#{name}, #{endpoint}, #{notifications})")
    int insert(PushDevice d);

    @Update("UPDATE push_device SET name=#{name}, endpoint=#{endpoint}, notifications=#{notifications} WHERE id=#{id}")
    int update(PushDevice d);

    @Delete("DELETE FROM push_device WHERE id = #{id}")
    int delete(Long id);
}
