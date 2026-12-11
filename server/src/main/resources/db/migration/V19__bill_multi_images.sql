-- V19：一笔账可以有多张材料
--   image_path 一直是第一张（旧版 App 只认它，照常能看、能换）；image_paths 是全部材料的路径，逗号分隔。
--   只有一张的账单 image_paths 为空，读的时候按 image_path 算——老数据就是这样，不用迁移
ALTER TABLE `record`
    ADD COLUMN image_paths VARCHAR(1000) NULL COMMENT '全部材料（逗号分隔的相对路径）；只有一张时为空，按 image_path 算' AFTER image_mime;
