-- 구글이 준 프로필 이미지 주소. 이메일 회원이나 이미지를 받지 못한 회원은 NULL이다.
ALTER TABLE users ADD COLUMN profile_image_url TEXT;
