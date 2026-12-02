use jni::objects::{JByteBuffer, JClass};
use jni::sys::{jboolean, jint};
use jni::JNIEnv;

fn coefficients(standard:i32, full:bool)->(i32,i32,i32,i32,i32,i32) {
    // Fixed-point Y'CbCr conversion, preserving the source's electrical RGB values.
    let (rv,gu,gv,bu)=match standard {
        1 => (1.5748,0.187324,0.468124,1.8556), // BT.709
        6 => (1.4746,0.164553,0.571353,1.8814), // BT.2020 SDR
        _ => (1.402,0.344136,0.714136,1.772),   // BT.601
    };
    let chroma=if full {1.0} else {255.0/224.0};
    let fixed=|x:f64| (x*16384.0).round() as i32;
    (fixed(if full {1.0} else {255.0/219.0}),fixed(rv*chroma),fixed(gu*chroma),fixed(gv*chroma),fixed(bu*chroma),if full {0} else {16})
}

struct Plane<'a> { data:&'a [u8], row:usize, pixel:usize }
fn convert(y:Plane<'_>,u:Plane<'_>,v:Plane<'_>,out:&mut [u8],width:usize,height:usize,left:usize,top:usize,standard:i32,full:bool)->bool {
    if width==0 || height==0 || width.checked_mul(height).and_then(|n|n.checked_mul(4)).is_none_or(|n|n>out.len()) { return false; }
    for (plane,cx,cy) in [(&y,left+width-1,top+height-1),(&u,(left+width-1)/2,(top+height-1)/2),(&v,(left+width-1)/2,(top+height-1)/2)] {
        if plane.row==0 || plane.pixel==0 || cy.checked_mul(plane.row).and_then(|r|cx.checked_mul(plane.pixel).and_then(|c|r.checked_add(c))).is_none_or(|n|n>=plane.data.len()) {return false;}
    }
    let (ys,rv,gu,gv,bu,offset)=coefficients(standard,full);
    let clip=|n:i32| ((n+8192)>>14).clamp(0,255) as u8;
    for row in 0..height {
        let yr=(row+top)*y.row;let ur=(row+top)/2*u.row;let vr=(row+top)/2*v.row;
        for col in 0..width {
            let xx=col+left;let yy=(y.data[yr+xx*y.pixel] as i32-offset)*ys;
            let cb=u.data[ur+xx/2*u.pixel] as i32-128;let cr=v.data[vr+xx/2*v.pixel] as i32-128;
            let i=(row*width+col)*4;
            out[i]=clip(yy+rv*cr);out[i+1]=clip(yy-gu*cb-gv*cr);out[i+2]=clip(yy+bu*cb);out[i+3]=255;
        }
    }
    true
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeYuv420ToRgba(
    env:JNIEnv,_class:JClass,y:JByteBuffer,u:JByteBuffer,v:JByteBuffer,out:JByteBuffer,
    width:jint,height:jint,left:jint,top:jint,y_row:jint,u_row:jint,v_row:jint,u_pixel:jint,v_pixel:jint,standard:jint,range:jint,
)->jboolean {
    if [width,height,y_row,u_row,v_row,u_pixel,v_pixel].iter().any(|n|*n<=0) || left<0 || top<0 || width>16384 || height>16384 {return 0;}
    let result=(|| {
        let (yp,up,vp,op)=(env.get_direct_buffer_address(&y).ok()?,env.get_direct_buffer_address(&u).ok()?,env.get_direct_buffer_address(&v).ok()?,env.get_direct_buffer_address(&out).ok()?);
        let (yn,un,vn,on)=(env.get_direct_buffer_capacity(&y).ok()?,env.get_direct_buffer_capacity(&u).ok()?,env.get_direct_buffer_capacity(&v).ok()?,env.get_direct_buffer_capacity(&out).ok()?);
        // Callers provide distinct Image planes and a separately allocated output buffer.
        // Reject aliasing before creating Rust's mutable slice.
        let overlaps=|p:*mut u8,n:usize| (p as usize)<(op as usize).saturating_add(on) && (op as usize)<(p as usize).saturating_add(n);
        if overlaps(yp,yn)||overlaps(up,un)||overlaps(vp,vn) {return Some(false);}
        Some(unsafe {convert(Plane{data:std::slice::from_raw_parts(yp,yn),row:y_row as usize,pixel:1},
            Plane{data:std::slice::from_raw_parts(up,un),row:u_row as usize,pixel:u_pixel as usize},
            Plane{data:std::slice::from_raw_parts(vp,vn),row:v_row as usize,pixel:v_pixel as usize},
            std::slice::from_raw_parts_mut(op,on),width as usize,height as usize,left as usize,top as usize,standard,range==1)})
    })();
    u8::from(result.unwrap_or(false))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn converts_padded_interleaved_planes_and_checks_bounds() {
        let y=[16,235,0,0,81,145,0,0];let u=[128,0];let v=[128,0];let mut out=[0;16];
        assert!(convert(Plane{data:&y,row:4,pixel:1},Plane{data:&u,row:2,pixel:2},Plane{data:&v,row:2,pixel:2},&mut out,2,2,0,0,1,false));
        assert_eq!(&out[0..4],&[0,0,0,255]);assert_eq!(&out[4..8],&[255,255,255,255]);
        assert!(!convert(Plane{data:&y,row:4,pixel:1},Plane{data:&u,row:2,pixel:2},Plane{data:&v,row:2,pixel:2},&mut out,4,4,0,0,1,false));
    }
    #[test]
    fn preserves_full_range_gray_and_odd_crops() {
        let y=[0,0,0,0,0,127,0,0,0,0,0,0,0,0,0,0];let uv=[128;4];let mut out=[0;4];
        assert!(convert(Plane{data:&y,row:4,pixel:1},Plane{data:&uv,row:2,pixel:1},Plane{data:&uv,row:2,pixel:1},&mut out,1,1,1,1,1,true));
        assert_eq!(out,[127,127,127,255]);
    }
}
